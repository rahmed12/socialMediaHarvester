package com.harvester.socialmediaharvester.platform.instagram;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.PlatformAccountNotFoundException;
import com.harvester.socialmediaharvester.model.CallCost;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.platform.instagram.InstagramGraphApi.GraphAnswer;
import com.harvester.socialmediaharvester.platform.instagram.InstagramGraphApi.GraphError;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Instagram's Harvester: reads the Handle through Business Discovery by its username, newest Post first, a page at a
 * time with Meta's cursors, until a Post is older than the Tracking Window. The counts come inline with each Post, so
 * one listing both finds new Posts and refreshes known ones. Every call's {@code X-App-Usage} is passed on to the
 * Rate Limit counter.
 */
class InstagramHarvester implements PlatformHarvester {

	/** Meta's Rate Limit is reported, not counted in units; each call is charged as one. */
	static final int CALL_COST = 1;

	/** How Meta writes times, such as {@code 2025-12-31T22:15:00+0000}. */
	static final DateTimeFormatter META_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssXX");

	private final InstagramGraphApi api;
	private final int pageSize;
	private final Clock clock;

	InstagramHarvester(InstagramGraphApi api, int pageSize, Clock clock) {
		this.api = api;
		this.pageSize = pageSize;
		this.clock = clock;
	}

	@Override
	public Mono<Harvest> harvest(HarvestRequest request, RateLimitCounter rateLimit) {
		return Mono.defer(() -> {
			if (request.handleName() == null) {
				return Mono.error(new IllegalArgumentException("Instagram is read by the Handle's name, not given"));
			}
			Optional<String> username = BusinessDiscovery.username(request.handleName());
			if (username.isEmpty()) {
				return Mono.error(new PlatformAccountNotFoundException(InstagramGraphApi.DISPLAY_NAME));
			}
			HarvestInProgress harvest = new HarvestInProgress(rateLimit);
			return page(username.get(), request.trackingWindowStart(), null, harvest)
					.then(Mono.fromSupplier(() -> harvest.finish(request.trackedPostIds())));
		});
	}

	/** One page of media, newest first; asks for the next one until a Post is older than {@code windowStart}. */
	private Mono<Void> page(String username, Instant windowStart, String afterCursor, HarvestInProgress harvest) {
		String fields = afterCursor == null ? BusinessDiscovery.firstPage(username, pageSize)
				: BusinessDiscovery.nextPage(username, pageSize, afterCursor);
		return harvest.call(fields)
				.flatMap(answer -> {
					JsonNode account = answer.path("business_discovery");
					if (afterCursor == null) {
						harvest.account = harvest.payload(null, withoutMedia(account));
					}
					JsonNode media = account.path("media");
					boolean pastWindow = false;
					for (JsonNode post : media.path("data")) {
						if (publishedBefore(post, windowStart)) {
							pastWindow = true;
							break;
						}
						text(post.path("id")).ifPresent(id -> harvest.posts.add(harvest.payload(id, post)));
					}
					Optional<String> nextCursor = text(media.at("/paging/cursors/after"));
					if (pastWindow || media.path("data").isEmpty() || nextCursor.isEmpty()) {
						harvest.listedTheWholeWindow = true;
						return Mono.empty();
					}
					return page(username, windowStart, nextCursor.get(), harvest);
				});
	}

	private static JsonNode withoutMedia(JsonNode account) {
		if (!(account.deepCopy() instanceof ObjectNode copy)) {
			return account;
		}
		copy.remove("media");
		return copy;
	}

	/** A Post whose time can't be read counts as inside the window. */
	private static boolean publishedBefore(JsonNode post, Instant windowStart) {
		return text(post.path("timestamp"))
				.flatMap(InstagramHarvester::metaTime)
				.map(publishedAt -> publishedAt.isBefore(windowStart))
				.orElse(false);
	}

	static Optional<Instant> metaTime(String text) {
		try {
			return Optional.of(OffsetDateTime.parse(text, META_TIME).toInstant());
		}
		catch (DateTimeParseException ex) {
			return Optional.empty();
		}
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
		private boolean listedTheWholeWindow;

		HarvestInProgress(RateLimitCounter rateLimit) {
			this.rateLimit = rateLimit;
		}

		/**
		 * Makes the call if the Rate Limit allows it and passes Meta's reported usage on. Once refused, by the
		 * counter or by Meta itself, makes no call at all and stays empty. An unknown username fails with
		 * {@link PlatformAccountNotFoundException}; any other refusal fails the Harvest.
		 */
		Mono<JsonNode> call(String fields) {
			if (stoppedAtRateLimit) {
				return Mono.empty();
			}
			return rateLimit.charge(CALL_COST)
					.flatMap(allowed -> {
						if (!allowed) {
							stoppedAtRateLimit = true;
							return Mono.empty();
						}
						calls.add(new CallCost(BusinessDiscovery.ENDPOINT, CALL_COST));
						return api.discover(fields).flatMap(this::read);
					});
		}

		private Mono<JsonNode> read(GraphAnswer answer) {
			Mono<Void> reported = answer.usage() == null ? Mono.empty() : rateLimit.reportUsage(answer.usage());
			if (!answer.refused()) {
				return reported.then(Mono.justOrEmpty(answer.body()));
			}
			GraphError error = answer.error();
			if (error.isRateLimit()) {
				stoppedAtRateLimit = true;
				return reported.then(error.isApplicationRequestLimit() ? rateLimit.reportLimitReached()
						: Mono.empty()).then(Mono.empty());
			}
			if (error.isUnknownUsername()) {
				return reported.then(Mono.error(new PlatformAccountNotFoundException(InstagramGraphApi.DISPLAY_NAME)));
			}
			return reported.then(Mono.error(error.failure()));
		}

		HarvestedPayload payload(String platformPostId, JsonNode content) {
			return new HarvestedPayload(platformPostId, DataLabel.PUBLIC, BusinessDiscovery.ENDPOINT,
					api.version(), clock.instant(), content.toString());
		}

		/**
		 * Business Discovery can't read one Post by its id: a Tracked Post is gone when a listing that reached past
		 * the window, unstopped, left it out.
		 */
		Harvest finish(List<String> trackedPostIds) {
			List<String> gone = List.of();
			if (listedTheWholeWindow && !stoppedAtRateLimit) {
				Set<String> listed = new HashSet<>();
				posts.forEach(post -> listed.add(post.platformPostId()));
				gone = trackedPostIds.stream().filter(id -> !listed.contains(id)).toList();
			}
			return new Harvest(account, posts, calls, stoppedAtRateLimit, gone);
		}
	}
}
