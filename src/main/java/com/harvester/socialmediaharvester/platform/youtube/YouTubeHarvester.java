package com.harvester.socialmediaharvester.platform.youtube;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.PlatformAccountNotFoundException;
import com.harvester.socialmediaharvester.model.CallCost;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * YouTube's Harvester: reads the channel, pages its uploads playlist newest-first until a video is older than the
 * Tracking Window, then fetches the videos inside it 50 at a time. Every call is a {@code list} call of one unit.
 * For an Authorized Handle it reads all of that with the owner's token, then each video's lifetime-to-date Private
 * Data from the Analytics API, charged to that API's own quota bucket. When YouTube refuses the owner's token, it
 * carries on with the API key and Public Data only.
 */
class YouTubeHarvester implements PlatformHarvester {

	private static final int VIDEOS_PER_CALL = 50;
	private static final String CHANNELS = "channels.list";
	private static final String PLAYLIST_ITEMS = "playlistItems.list";
	private static final String VIDEOS = "videos.list";
	private static final String REPORTS = "reports.query";
	/** YouTube Analytics counts its days in Pacific time. */
	private static final ZoneId ANALYTICS_DAY_ZONE = ZoneId.of("America/Los_Angeles");

	private final YouTubeDataApi api;
	private final YouTubeAnalyticsApi analytics;
	private final int videosPerReport;
	private final Clock clock;

	YouTubeHarvester(YouTubeDataApi api, YouTubeAnalyticsApi analytics, int videosPerReport, Clock clock) {
		this.api = api;
		this.analytics = analytics;
		this.videosPerReport = videosPerReport;
		this.clock = clock;
	}

	@Override
	public Mono<Harvest> harvest(HarvestRequest request, RateLimitCounter rateLimit) {
		return Mono.defer(() -> {
			HarvestInProgress harvest = new HarvestInProgress(rateLimit, request.ownerToken());
			return channel(request.platformAccountId(), harvest)
					.flatMap(uploads -> videoIdsInWindow(uploads, request.trackingWindowStart(), null,
							new LinkedHashSet<>(), harvest))
					.flatMap(videoIds -> videos(videoIds, harvest)
							.then(Mono.defer(() -> privateData(request.platformAccountId(), videoIds, harvest))))
					.then(Mono.fromSupplier(harvest::finish));
		});
	}

	/** Records the channel as the account payload and gives its uploads playlist. */
	private Mono<String> channel(String channelId, HarvestInProgress harvest) {
		Map<String, String> query = Map.of("part", "snippet,statistics,contentDetails", "id", channelId);
		return harvest.dataCall(CHANNELS, "channels", query)
				.flatMap(answer -> {
					JsonNode channel = answer.path("items").path(0);
					if (!channel.isObject()) {
						return Mono.error(new PlatformAccountNotFoundException(YouTubeDataApi.DISPLAY_NAME));
					}
					harvest.account = harvest.payload(null, CHANNELS, channel);
					return Mono.justOrEmpty(text(channel.at("/contentDetails/relatedPlaylists/uploads")));
				});
	}

	/** The ids of every video published since {@code windowStart}, newest first, one page at a time. */
	private Mono<List<String>> videoIdsInWindow(String uploadsPlaylist, Instant windowStart, String pageToken,
			Set<String> videoIds, HarvestInProgress harvest) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("part", "contentDetails");
		query.put("playlistId", uploadsPlaylist);
		query.put("maxResults", String.valueOf(VIDEOS_PER_CALL));
		if (pageToken != null) {
			query.put("pageToken", pageToken);
		}
		return harvest.dataCall(PLAYLIST_ITEMS, "playlistItems", query)
				.flatMap(page -> {
					boolean pastWindow = false;
					for (JsonNode item : page.path("items")) {
						if (publishedBefore(item, windowStart)) {
							pastWindow = true;
						}
						else {
							text(item.at("/contentDetails/videoId")).ifPresent(videoIds::add);
						}
					}
					String nextPage = text(page.path("nextPageToken")).orElse(null);
					if (pastWindow || nextPage == null) {
						return Mono.just(List.copyOf(videoIds));
					}
					return videoIdsInWindow(uploadsPlaylist, windowStart, nextPage, videoIds, harvest);
				})
				.switchIfEmpty(Mono.fromSupplier(() -> List.copyOf(videoIds)));
	}

	/** A video YouTube hasn't published yet has no {@code videoPublishedAt} and counts as inside the window. */
	private static boolean publishedBefore(JsonNode playlistItem, Instant windowStart) {
		return text(playlistItem.at("/contentDetails/videoPublishedAt"))
				.map(YouTubeHarvester::instantOrNull)
				.map(publishedAt -> publishedAt.isBefore(windowStart))
				.orElse(false);
	}

	private static Instant instantOrNull(String text) {
		try {
			return Instant.parse(text);
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	private Mono<Void> videos(List<String> videoIds, HarvestInProgress harvest) {
		return Flux.fromIterable(batches(videoIds, VIDEOS_PER_CALL))
				.concatMap(batch -> harvest.dataCall(VIDEOS, "videos",
						Map.of("part", "snippet,contentDetails,statistics,liveStreamingDetails", "id",
								String.join(",", batch))))
				.doOnNext(answer -> answer.path("items").forEach(video -> text(video.path("id"))
						.ifPresent(id -> harvest.posts.add(harvest.payload(id, VIDEOS, video)))))
				.then();
	}

	/**
	 * An Authorized Handle's Private Data: one Analytics report per batch of videos, each row becoming that video's
	 * Private payload. Nothing for a plain Handle, or once YouTube has refused the owner's token.
	 */
	private Mono<Void> privateData(String channelId, List<String> videoIds, HarvestInProgress harvest) {
		if (harvest.ownerToken == null || videoIds.isEmpty()) {
			return Mono.empty();
		}
		LocalDate until = LocalDate.ofInstant(clock.instant(), ANALYTICS_DAY_ZONE);
		return Flux.fromIterable(batches(videoIds, videosPerReport))
				.concatMap(batch -> harvest.analyticsCall(() -> analytics.videoReport(channelId, batch, until,
						harvest.ownerToken)))
				.doOnNext(report -> report.path("rows").forEach(row -> text(row.path(0))
						.ifPresent(id -> harvest.posts.add(harvest.privatePayload(id, report, row)))))
				.onErrorResume(AuthorizationRejectedException.class, rejected -> {
					harvest.ownerTokenRejected();
					return Mono.empty();
				})
				.then();
	}

	private static List<List<String>> batches(List<String> ids, int size) {
		List<List<String>> batches = new ArrayList<>();
		for (int start = 0; start < ids.size(); start += size) {
			batches.add(ids.subList(start, Math.min(start + size, ids.size())));
		}
		return batches;
	}

	private static Optional<String> text(JsonNode node) {
		return node.isString() && !node.stringValue().isEmpty() ? Optional.of(node.stringValue())
				: Optional.empty();
	}

	/** One Harvest being collected; its calls run one after another, never at once. */
	private final class HarvestInProgress {

		private final RateLimitCounter rateLimit;
		private final List<CallCost> calls = new ArrayList<>();
		private final List<HarvestedPayload> posts = new ArrayList<>();
		private HarvestedPayload account;
		private boolean stoppedAtRateLimit;
		/** The owner's token while YouTube accepts it; {@code null} for a plain Handle or once refused. */
		private Secret ownerToken;
		private boolean ownerTokenRejected;

		HarvestInProgress(RateLimitCounter rateLimit, Secret ownerToken) {
			this.rateLimit = rateLimit;
			this.ownerToken = ownerToken;
		}

		/**
		 * A Data API call, with the owner's token while there is one. When YouTube refuses the token, the same call
		 * again with the API key, as every later one.
		 */
		Mono<JsonNode> dataCall(String endpoint, String resource, Map<String, String> query) {
			return call(endpoint, () -> rateLimit.charge(YouTubeDataApi.LIST_COST), YouTubeDataApi.LIST_COST,
					() -> api.list(resource, query, JsonNode.class, ownerToken))
					.onErrorResume(AuthorizationRejectedException.class, rejected -> {
						ownerTokenRejected();
						return dataCall(endpoint, resource, query);
					});
		}

		Mono<JsonNode> analyticsCall(Supplier<Mono<JsonNode>> request) {
			return call(REPORTS,
					() -> rateLimit.charge(YouTubeAnalyticsApi.QUOTA_BUCKET, YouTubeAnalyticsApi.REPORT_COST),
					YouTubeAnalyticsApi.REPORT_COST, request);
		}

		/** Makes the call if the Rate Limit allows it; once refused, makes no call at all and stays empty. */
		private <T> Mono<T> call(String endpoint, Supplier<Mono<Boolean>> charge, int units,
				Supplier<Mono<T>> request) {
			if (stoppedAtRateLimit) {
				return Mono.empty();
			}
			return charge.get().flatMap(allowed -> {
				if (!allowed) {
					stoppedAtRateLimit = true;
					return Mono.empty();
				}
				calls.add(new CallCost(endpoint, units));
				return request.get();
			});
		}

		void ownerTokenRejected() {
			ownerToken = null;
			ownerTokenRejected = true;
		}

		/** Public Data, read with the owner's token while YouTube accepts it. */
		HarvestedPayload payload(String platformPostId, String endpoint, JsonNode content) {
			return new HarvestedPayload(platformPostId, DataLabel.PUBLIC, endpoint, YouTubeDataApi.VERSION,
					clock.instant(), content.toString(), ownerToken != null);
		}

		/** One video's Private Data: the report as YouTube sent it, narrowed to that video's row. */
		HarvestedPayload privatePayload(String videoId, JsonNode report, JsonNode row) {
			ObjectNode oneRow = (ObjectNode) report.deepCopy();
			oneRow.putArray("rows").add(row);
			return new HarvestedPayload(videoId, DataLabel.PRIVATE, REPORTS, YouTubeAnalyticsApi.VERSION,
					clock.instant(), oneRow.toString(), true);
		}

		Harvest finish() {
			return new Harvest(account, posts, calls, stoppedAtRateLimit, ownerTokenRejected);
		}
	}
}
