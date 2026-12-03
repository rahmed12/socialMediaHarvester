package com.harvester.socialmediaharvester.platform.youtube;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.PlatformAccountNotFoundException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.model.CallCost;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * YouTube's Harvester: reads the channel, pages its uploads playlist newest-first until a video is older than the
 * Tracking Window, then fetches the videos inside it 50 at a time. Every call is a {@code list} call of one unit.
 */
class YouTubeHarvester implements PlatformHarvester {

	private static final int VIDEOS_PER_CALL = 50;
	private static final String CHANNELS = "channels.list";
	private static final String PLAYLIST_ITEMS = "playlistItems.list";
	private static final String VIDEOS = "videos.list";

	private final YouTubeDataApi api;
	private final Clock clock;

	YouTubeHarvester(YouTubeDataApi api, Clock clock) {
		this.api = api;
		this.clock = clock;
	}

	@Override
	public Mono<Harvest> harvest(HarvestRequest request, RateLimitCounter rateLimit) {
		return Mono.defer(() -> {
			HarvestInProgress harvest = new HarvestInProgress(rateLimit);
			return channel(request.platformAccountId(), harvest)
					.flatMap(uploads -> videoIdsInWindow(uploads, request.trackingWindowStart(), null,
							new LinkedHashSet<>(), harvest))
					.flatMap(videoIds -> videos(withTrackedPosts(videoIds, request.trackedPostIds()),
							Set.copyOf(request.trackedPostIds()), harvest))
					.then(Mono.fromSupplier(harvest::finish));
		});
	}

	/** Records the channel as the account payload and gives its uploads playlist. */
	private Mono<String> channel(String channelId, HarvestInProgress harvest) {
		Map<String, String> query = Map.of("part", "snippet,statistics,contentDetails", "id", channelId);
		return harvest.call(CHANNELS, api.list("channels", query, JsonNode.class))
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
		return harvest.call(PLAYLIST_ITEMS, api.list("playlistItems", query, JsonNode.class))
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

	/** Tracked Posts no longer in the uploads playlist are fetched too: only videos.list can say they are gone. */
	private static List<String> withTrackedPosts(List<String> videoIdsInWindow, List<String> trackedPostIds) {
		Set<String> videoIds = new LinkedHashSet<>(videoIdsInWindow);
		videoIds.addAll(trackedPostIds);
		return List.copyOf(videoIds);
	}

	/**
	 * Fetches the videos 50 at a time. A Tracked Post asked for that YouTube leaves out of its answer is gone; an
	 * upcoming premiere or scheduled stream is skipped until it is published or live.
	 */
	private Mono<Void> videos(List<String> videoIds, Set<String> trackedPostIds, HarvestInProgress harvest) {
		List<List<String>> batches = new ArrayList<>();
		for (int start = 0; start < videoIds.size(); start += VIDEOS_PER_CALL) {
			batches.add(videoIds.subList(start, Math.min(start + VIDEOS_PER_CALL, videoIds.size())));
		}
		return Flux.fromIterable(batches)
				.concatMap(batch -> harvest.call(VIDEOS, api.list("videos",
						Map.of("part", "snippet,contentDetails,statistics,liveStreamingDetails", "id",
								String.join(",", batch)),
						JsonNode.class))
						.doOnNext(answer -> collectVideos(batch, answer, trackedPostIds, harvest)))
				.then();
	}

	private void collectVideos(List<String> batch, JsonNode answer, Set<String> trackedPostIds,
			HarvestInProgress harvest) {
		Set<String> returned = new LinkedHashSet<>();
		for (JsonNode video : answer.path("items")) {
			Optional<String> id = text(video.path("id"));
			id.ifPresent(returned::add);
			if (id.isPresent() && !isUpcoming(video)) {
				harvest.posts.add(harvest.payload(id.get(), VIDEOS, video));
			}
		}
		batch.stream()
				.filter(trackedPostIds::contains)
				.filter(id -> !returned.contains(id))
				.forEach(harvest.gone::add);
	}

	private static boolean isUpcoming(JsonNode video) {
		return text(video.at("/snippet/liveBroadcastContent")).filter("upcoming"::equals).isPresent();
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
		private final List<String> gone = new ArrayList<>();
		private HarvestedPayload account;
		private boolean stoppedAtRateLimit;

		HarvestInProgress(RateLimitCounter rateLimit) {
			this.rateLimit = rateLimit;
		}

		/**
		 * Makes the call if the Rate Limit allows it; once refused, by the counter or by YouTube itself, makes no
		 * call at all and stays empty.
		 */
		<T> Mono<T> call(String endpoint, Mono<T> request) {
			if (stoppedAtRateLimit) {
				return Mono.empty();
			}
			return rateLimit.charge(YouTubeDataApi.LIST_COST)
					.flatMap(allowed -> {
						if (!allowed) {
							stoppedAtRateLimit = true;
							return Mono.empty();
						}
						calls.add(new CallCost(endpoint, YouTubeDataApi.LIST_COST));
						return request.onErrorResume(PlatformRateLimitReachedException.class, refused -> {
							stoppedAtRateLimit = true;
							return Mono.empty();
						});
					});
		}

		HarvestedPayload payload(String platformPostId, String endpoint, JsonNode content) {
			return new HarvestedPayload(platformPostId, DataLabel.PUBLIC, endpoint, YouTubeDataApi.VERSION,
					clock.instant(), content.toString());
		}

		Harvest finish() {
			return new Harvest(account, posts, calls, stoppedAtRateLimit, gone);
		}
	}
}
