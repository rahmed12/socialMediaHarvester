package com.harvester.socialmediaharvester.platform.facebook;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Answer;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Error;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.AccountNotCollectableException;
import com.harvester.socialmediaharvester.exception.PlatformAccountNotFoundException;
import com.harvester.socialmediaharvester.model.CallCost;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * Facebook's Harvester. It first picks the token to read the Page with: the Page token the System User holds for one
 * of our own Pages, or, for any other Page while {@code facebook.public-pages-enabled} is on, the System User token
 * itself. The reading doesn't depend on which token it got: the Page's counts, then its feed since the Tracking
 * Window's start, then its Reels newest first until one is older than the window, a page at a time with Meta's
 * cursors. Every call's reported usage is passed on to the Rate Limit counter, Meta's, shared with Instagram.
 */
class FacebookHarvester implements PlatformHarvester {

	/** Meta's Rate Limit is reported, not counted in units; each call is charged as one. */
	static final int CALL_COST = 1;

	private final FacebookGraphApi api;
	private final boolean publicPagesEnabled;
	private final Clock clock;

	FacebookHarvester(FacebookGraphApi api, boolean publicPagesEnabled, Clock clock) {
		this.api = api;
		this.publicPagesEnabled = publicPagesEnabled;
		this.clock = clock;
	}

	@Override
	public Mono<Harvest> harvest(HarvestRequest request, RateLimitCounter rateLimit) {
		return Mono.defer(() -> {
			HarvestInProgress harvest = new HarvestInProgress(rateLimit);
			String pageId = request.platformAccountId();
			return tokenFor(pageId, null, harvest)
					.flatMap(token -> read(pageId, request.trackingWindowStart(), token, harvest))
					.then(Mono.fromSupplier(() -> harvest.finish(request.trackedPostIds())));
		});
	}

	/**
	 * The Page token the System User holds for the Page, looked for a page of our Pages at a time; the System User
	 * token for a Page we don't own while public Pages are on. Empty once the Rate Limit stopped the Harvest.
	 */
	private Mono<Secret> tokenFor(String pageId, String afterCursor, HarvestInProgress harvest) {
		return harvest.call(FacebookGraphApi.OWN_PAGES, () -> api.ownPages("id,access_token", afterCursor))
				.flatMap(answer -> {
					for (JsonNode page : answer.path("data")) {
						Optional<String> token = text(page.path("access_token"));
						if (pageId.equals(page.path("id").asString("")) && token.isPresent()) {
							return Mono.just(new Secret(token.get()));
						}
					}
					Optional<String> next = nextCursor(answer);
					if (next.isPresent()) {
						return tokenFor(pageId, next.get(), harvest);
					}
					return publicPagesEnabled ? api.systemUserToken()
							: Mono.error(new AccountNotCollectableException(FacebookPlatform.NOT_OUR_PAGE));
				});
	}

	/** Reads the Page with {@code token}, whichever token it is. */
	private Mono<Void> read(String pageId, Instant windowStart, Secret token, HarvestInProgress harvest) {
		return harvest.call(FacebookGraphApi.PAGE, () -> api.page(pageId, token))
				.doOnNext(page -> harvest.account = harvest.payload(null, FacebookGraphApi.PAGE, page))
				.then(Mono.defer(() -> feed(pageId, windowStart, null, token, harvest)))
				.then(Mono.defer(() -> reels(pageId, windowStart, null, token, harvest)));
	}

	/** The feed asks Meta for the window only ({@code since}); a Post older than it still ends the paging. */
	private Mono<Void> feed(String pageId, Instant windowStart, String afterCursor, Secret token,
			HarvestInProgress harvest) {
		return harvest.call(FacebookGraphApi.FEED,
				() -> api.feed(pageId, windowStart.getEpochSecond(), afterCursor, token))
				.flatMap(answer -> {
					if (harvest.collect(answer, windowStart, FacebookGraphApi.FEED)) {
						harvest.feedListed = true;
						return Mono.empty();
					}
					return feed(pageId, windowStart, nextCursor(answer).orElseThrow(), token, harvest);
				});
	}

	/** Reels newest first, until one is older than the window. */
	private Mono<Void> reels(String pageId, Instant windowStart, String afterCursor, Secret token,
			HarvestInProgress harvest) {
		return harvest.call(FacebookGraphApi.REELS, () -> api.reels(pageId, afterCursor, token))
				.flatMap(answer -> {
					if (harvest.collect(answer, windowStart, FacebookGraphApi.REELS)) {
						harvest.reelsListed = true;
						return Mono.empty();
					}
					return reels(pageId, windowStart, nextCursor(answer).orElseThrow(), token, harvest);
				});
	}

	/** Meta's {@code after} cursor, when the answer says there is a next page. */
	private static Optional<String> nextCursor(JsonNode answer) {
		JsonNode paging = answer.path("paging");
		return paging.path("next").isMissingNode() ? Optional.empty() : text(paging.at("/cursors/after"));
	}

	/** A Post whose time can't be read counts as inside the window. */
	private static boolean publishedBefore(JsonNode post, Instant windowStart) {
		return text(post.path("created_time"))
				.flatMap(MetaGraphApi::time)
				.map(publishedAt -> publishedAt.isBefore(windowStart))
				.orElse(false);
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
		private boolean feedListed;
		private boolean reelsListed;

		HarvestInProgress(RateLimitCounter rateLimit) {
			this.rateLimit = rateLimit;
		}

		/**
		 * Makes the call if the Rate Limit allows it and passes Meta's reported usage on. Once refused, by the
		 * counter or by Meta itself, makes no call at all and stays empty. A Page Meta doesn't know fails with
		 * {@link PlatformAccountNotFoundException}; any other refusal fails the Harvest.
		 */
		Mono<JsonNode> call(String endpoint, Supplier<Mono<Answer>> request) {
			return Mono.defer(() -> {
				if (stoppedAtRateLimit) {
					return Mono.empty();
				}
				return rateLimit.charge(CALL_COST)
						.flatMap(allowed -> {
							if (!allowed) {
								stoppedAtRateLimit = true;
								return Mono.empty();
							}
							calls.add(new CallCost(endpoint, CALL_COST));
							return request.get().flatMap(this::read);
						});
			});
		}

		private Mono<JsonNode> read(Answer answer) {
			Mono<Void> reported = answer.usage() == null ? Mono.empty() : rateLimit.reportUsage(answer.usage());
			if (!answer.refused()) {
				return reported.then(Mono.justOrEmpty(answer.body()));
			}
			Error error = answer.error();
			if (error.isRateLimit()) {
				stoppedAtRateLimit = true;
				return reported.then(error.isApplicationRequestLimit() ? rateLimit.reportLimitReached()
						: Mono.empty()).then(Mono.empty());
			}
			if (FacebookGraphApi.isUnknownPage(error)) {
				return reported.then(Mono.error(new PlatformAccountNotFoundException(FacebookGraphApi.DISPLAY_NAME)));
			}
			return reported.then(Mono.error(error.failure(FacebookGraphApi.DISPLAY_NAME)));
		}

		/** Keeps the page's Posts inside the window; whether the listing is complete, so no next page is read. */
		boolean collect(JsonNode answer, Instant windowStart, String endpoint) {
			JsonNode data = answer.path("data");
			for (JsonNode post : data) {
				if (publishedBefore(post, windowStart)) {
					return true;
				}
				text(post.path("id")).ifPresent(id -> posts.add(payload(id, endpoint, post)));
			}
			return data.isEmpty() || nextCursor(answer).isEmpty();
		}

		HarvestedPayload payload(String platformPostId, String endpoint, JsonNode content) {
			return new HarvestedPayload(platformPostId, DataLabel.PUBLIC, endpoint, api.version(), clock.instant(),
					content.toString());
		}

		/**
		 * The feed is read by date, so a Tracked Post is gone when the complete listing of the window's feed and
		 * Reels, unstopped, left it out.
		 */
		Harvest finish(List<String> trackedPostIds) {
			List<String> gone = List.of();
			if (feedListed && reelsListed && !stoppedAtRateLimit) {
				Set<String> listed = new HashSet<>();
				posts.forEach(post -> listed.add(post.platformPostId()));
				gone = trackedPostIds.stream().filter(id -> !listed.contains(id)).toList();
			}
			return new Harvest(account, posts, calls, stoppedAtRateLimit, gone);
		}
	}
}
