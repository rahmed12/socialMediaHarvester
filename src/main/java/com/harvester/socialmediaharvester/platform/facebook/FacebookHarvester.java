package com.harvester.socialmediaharvester.platform.facebook;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Answer;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Error;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.AccountNotCollectableException;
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

/**
 * Facebook's Harvester. It first picks the token to read the Page with: the Page token the System User holds for one
 * of our own Pages, or, for any other Page while {@code facebook.public-pages-enabled} is on, the System User token
 * itself. An Authorized Handle's Page is read with the owner's Page token instead, and each listed Post's lifetime
 * Insights are added as Private Data; when Meta refuses that token, the Harvest starts over with the System User and
 * reports the token rejected. The reading doesn't depend on which token it got: the Page's counts, then its feed
 * since the Tracking Window's start, then its Reels newest first until one is older than the window, a page at a
 * time with Meta's cursors. Every call's reported usage is passed on to the Rate Limit counter, Meta's, shared with
 * Instagram.
 */
class FacebookHarvester implements PlatformHarvester {

	private static final Logger log = LoggerFactory.getLogger(FacebookHarvester.class);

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
			String pageId = request.platformAccountId();
			HarvestInProgress harvest = new HarvestInProgress(rateLimit, pageId);
			Mono<Harvest> publicHarvest = Mono.defer(() -> tokenFor(pageId, null, harvest)
					.flatMap(token -> read(pageId, request.trackingWindowStart(), token, harvest))
					.then(Mono.fromSupplier(() -> harvest.finish(request.trackedPostIds()))));
			if (!request.authorized()) {
				return publicHarvest;
			}
			return ownersHarvest(request, harvest)
					.onErrorResume(AuthorizationRejectedException.class, rejected -> {
						harvest.startOverWithoutTheOwnersToken();
						return publicHarvest;
					});
		});
	}

	/**
	 * The Page read with the owner's Page token, no System User call needed, then each listed Post's lifetime
	 * Insights as Private Data. Fails with {@link AuthorizationRejectedException} as soon as Meta refuses the token.
	 */
	private Mono<Harvest> ownersHarvest(HarvestRequest request, HarvestInProgress harvest) {
		Secret token = request.ownerToken();
		harvest.withOwnerToken = true;
		return read(request.platformAccountId(), request.trackingWindowStart(), token, harvest)
				.thenMany(Flux.defer(() -> Flux.fromIterable(List.copyOf(harvest.insightsOf.entrySet()))))
				.concatMap(post -> insights(post.getKey(), post.getValue(), token, harvest))
				.then(Mono.fromSupplier(() -> harvest.finish(request.trackedPostIds())));
	}

	/**
	 * One Post's lifetime Insights, as Private Data. Meta refusing them for this Post alone (a Page under 100 likes,
	 * or a Post too old, for example) leaves the Post without Private Data; a refused token fails the owner's read.
	 */
	private Mono<Void> insights(String postId, String pagePostId, Secret token, HarvestInProgress harvest) {
		return harvest.answer(FacebookGraphApi.INSIGHTS, () -> api.insights(pagePostId, token))
				.flatMap(answer -> {
					if (answer.refused() && !answer.error().isTokenInvalid()) {
						log.warn("Facebook gave no Insights for Post {}: error code {}, subcode {}", postId,
								answer.error().code(), answer.error().subcode());
						return Mono.empty();
					}
					return harvest.read(answer);
				})
				.doOnNext(insights -> harvest.posts.add(
						harvest.payload(postId, FacebookGraphApi.INSIGHTS, DataLabel.PRIVATE, insights)))
				.then();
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
		private final String pageId;
		private final List<CallCost> calls = new ArrayList<>();
		private final List<HarvestedPayload> posts = new ArrayList<>();
		/** Each listed Post's id and the Page Post whose Insights are its Private Data, in listing order. */
		private final Map<String, String> insightsOf = new LinkedHashMap<>();
		/** Feed Posts dropped because they are a listed Reel's Page Post: still listed, never gone. */
		private final Set<String> listedAsReels = new HashSet<>();
		private HarvestedPayload account;
		private boolean stoppedAtRateLimit;
		private boolean feedListed;
		private boolean reelsListed;
		private boolean withOwnerToken;
		private boolean ownerTokenRejected;

		HarvestInProgress(RateLimitCounter rateLimit, String pageId) {
			this.rateLimit = rateLimit;
			this.pageId = pageId;
		}

		/**
		 * Makes the call and reads its answer: a Page Meta doesn't know fails with
		 * {@link PlatformAccountNotFoundException}, the owner's token refused with
		 * {@link AuthorizationRejectedException}, and any other refusal fails the Harvest.
		 */
		Mono<JsonNode> call(String endpoint, Supplier<Mono<Answer>> request) {
			return answer(endpoint, request).flatMap(this::read);
		}

		/**
		 * Makes the call if the Rate Limit allows it and passes Meta's reported usage on. Once refused, by the
		 * counter or by Meta itself, makes no call at all and stays empty. Any other answer, refused or not, is the
		 * caller's to read.
		 */
		Mono<Answer> answer(String endpoint, Supplier<Mono<Answer>> request) {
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
							return request.get().flatMap(this::reported);
						});
			});
		}

		private Mono<Answer> reported(Answer answer) {
			Mono<Void> reported = answer.usage() == null ? Mono.empty() : rateLimit.reportUsage(answer.usage());
			if (!answer.refused() || !answer.error().isRateLimit()) {
				return reported.thenReturn(answer);
			}
			stoppedAtRateLimit = true;
			return reported.then(answer.error().isApplicationRequestLimit() ? rateLimit.reportLimitReached()
					: Mono.empty()).then(Mono.empty());
		}

		Mono<JsonNode> read(Answer answer) {
			if (!answer.refused()) {
				return Mono.justOrEmpty(answer.body());
			}
			Error error = answer.error();
			if (withOwnerToken && error.isCredentialRefused()) {
				return Mono.error(new AuthorizationRejectedException(FacebookGraphApi.DISPLAY_NAME));
			}
			if (FacebookGraphApi.isUnknownPage(error)) {
				return Mono.error(new PlatformAccountNotFoundException(FacebookGraphApi.DISPLAY_NAME));
			}
			return Mono.error(error.failure(FacebookGraphApi.DISPLAY_NAME));
		}

		/**
		 * Keeps the page's Posts inside the window; whether the listing is complete, so no next page is read. The
		 * feed is read before the Reels, so a Reel whose Page Post the feed also listed replaces that feed Post: one
		 * Post, its Insights read once.
		 */
		boolean collect(JsonNode answer, Instant windowStart, String endpoint) {
			JsonNode data = answer.path("data");
			for (JsonNode post : data) {
				if (publishedBefore(post, windowStart)) {
					return true;
				}
				text(post.path("id")).ifPresent(id -> {
					Optional<String> pagePost = pagePostOf(id, endpoint, post);
					if (FacebookGraphApi.REELS.equals(endpoint)) {
						pagePost.ifPresent(this::dropFeedPost);
					}
					posts.add(payload(id, endpoint, post));
					pagePost.ifPresent(postId -> insightsOf.putIfAbsent(id, postId));
				});
			}
			return data.isEmpty() || nextCursor(answer).isEmpty();
		}

		private void dropFeedPost(String pagePost) {
			if (posts.removeIf(post -> pagePost.equals(post.platformPostId())
					&& FacebookGraphApi.FEED.equals(post.endpoint()))) {
				insightsOf.remove(pagePost);
				listedAsReels.add(pagePost);
			}
		}

		/** A feed Post is a Page Post itself; a Reel names its Page Post in {@code post_id}. */
		private Optional<String> pagePostOf(String id, String endpoint, JsonNode post) {
			if (!FacebookGraphApi.REELS.equals(endpoint)) {
				return Optional.of(id);
			}
			return text(post.path("post_id")).map(postId -> pageId + "_" + postId);
		}

		HarvestedPayload payload(String platformPostId, String endpoint, JsonNode content) {
			return payload(platformPostId, endpoint, DataLabel.PUBLIC, content);
		}

		HarvestedPayload payload(String platformPostId, String endpoint, DataLabel label, JsonNode content) {
			return new HarvestedPayload(platformPostId, label, endpoint, api.version(), clock.instant(),
					content.toString(), withOwnerToken);
		}

		/** Meta refused the owner's token: what it read is dropped, the calls made stay counted. */
		void startOverWithoutTheOwnersToken() {
			ownerTokenRejected = true;
			withOwnerToken = false;
			account = null;
			posts.clear();
			insightsOf.clear();
			listedAsReels.clear();
			feedListed = false;
			reelsListed = false;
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
				listed.addAll(listedAsReels);
				gone = trackedPostIds.stream().filter(id -> !listed.contains(id)).toList();
			}
			return new Harvest(account, posts, calls, stoppedAtRateLimit, gone, ownerTokenRejected);
		}
	}
}
