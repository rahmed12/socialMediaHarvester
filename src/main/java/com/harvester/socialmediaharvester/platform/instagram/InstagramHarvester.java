package com.harvester.socialmediaharvester.platform.instagram;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Answer;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Error;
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
 * Instagram's Harvester. A plain Handle is read through Business Discovery by its username, newest Post first, a page
 * at a time with Meta's cursors, until a Post is older than the Tracking Window; the counts come inline with each
 * Post, so one listing both finds new Posts and refreshes known ones. Business Discovery uses Instagram's own System
 * User token, else Facebook's: when the first is unset, or Meta rejects it, the Harvest goes on with Facebook's. Its
 * discovery account is the setting, else found first through the System User's Pages (a counted call). An
 * Authorized Handle is read with the owner's
 * Page token instead: the account, its media by date, then each Post's lifetime Insights as Private Data. When Meta
 * refuses that token, the Harvest starts over through Business Discovery and reports the token rejected. Every call's
 * reported usage is passed on to the Rate Limit counter.
 */
class InstagramHarvester implements PlatformHarvester {

	private static final Logger log = LoggerFactory.getLogger(InstagramHarvester.class);

	/** Meta's Rate Limit is reported, not counted in units; each call is charged as one. */
	static final int CALL_COST = 1;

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
			HarvestInProgress harvest = new HarvestInProgress(rateLimit);
			Mono<Harvest> publicHarvest = Mono.defer(() -> publicHarvest(request, harvest));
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

	private Mono<Harvest> publicHarvest(HarvestRequest request, HarvestInProgress harvest) {
		if (request.handleName() == null) {
			return Mono.error(new IllegalArgumentException("Instagram is read by the Handle's name, not given"));
		}
		Optional<String> username = BusinessDiscovery.username(request.handleName());
		if (username.isEmpty()) {
			return Mono.error(new PlatformAccountNotFoundException(InstagramGraphApi.DISPLAY_NAME));
		}
		return api.discoveryAccountId(harvest.systemUserTokens,
						call -> harvest.call(InstagramGraphApi.PAGES_ENDPOINT, call))
				.flatMap(discoveryAccountId -> discoveryPage(discoveryAccountId, username.get(),
						request.trackingWindowStart(), null, harvest))
				.then(Mono.fromSupplier(() -> harvest.finish(request.trackedPostIds())));
	}

	/** One page of media, newest first; asks for the next one until a Post is older than {@code windowStart}. */
	private Mono<Void> discoveryPage(String discoveryAccountId, String username, Instant windowStart,
			String afterCursor, HarvestInProgress harvest) {
		String fields = afterCursor == null ? BusinessDiscovery.firstPage(username, pageSize)
				: BusinessDiscovery.nextPage(username, pageSize, afterCursor);
		return harvest.call(BusinessDiscovery.ENDPOINT,
						api.discover(discoveryAccountId, fields, harvest.systemUserTokens))
				.flatMap(answer -> harvest.systemUserTokens.fallBackFrom(answer)
						? discoveryPage(discoveryAccountId, username, windowStart, afterCursor, harvest)
						: harvest.readDiscovery(answer).flatMap(read -> readDiscoveryPage(read, discoveryAccountId,
								username, windowStart, afterCursor, harvest)));
	}

	/** Keeps one page Meta answered, then asks for the next unless the window is listed. */
	private Mono<Void> readDiscoveryPage(JsonNode answer, String discoveryAccountId, String username,
			Instant windowStart, String afterCursor, HarvestInProgress harvest) {
		JsonNode account = answer.path("business_discovery");
		if (afterCursor == null) {
			harvest.account = harvest.publicPayload(BusinessDiscovery.ENDPOINT, null, withoutMedia(account));
		}
		JsonNode media = account.path("media");
		boolean pastWindow = harvest.addPostsInWindow(media, windowStart, BusinessDiscovery.ENDPOINT);
		Optional<String> nextCursor = text(media.at("/paging/cursors/after"));
		if (pastWindow || media.path("data").isEmpty() || nextCursor.isEmpty()) {
			harvest.listedTheWholeWindow = true;
			return Mono.empty();
		}
		return discoveryPage(discoveryAccountId, username, windowStart, nextCursor.get(), harvest);
	}

	/**
	 * The account and its media read with the owner's token, then each listed Post's Insights. Fails with
	 * {@link AuthorizationRejectedException} as soon as Meta refuses the token.
	 */
	private Mono<Harvest> ownersHarvest(HarvestRequest request, HarvestInProgress harvest) {
		Secret token = request.ownerToken();
		String accountId = request.platformAccountId();
		return harvest.call(OwnerReads.ACCOUNT, api.withOwnerToken(accountId, OwnerReads.account(), token))
				.flatMap(harvest::readWithOwnerToken)
				.flatMap(account -> {
					harvest.account = harvest.ownersPayload(OwnerReads.ACCOUNT, DataLabel.PUBLIC, null, account);
					return ownersMediaPage(request, null, harvest);
				})
				.thenMany(Flux.defer(() -> Flux.fromIterable(harvest.listedPostIds())))
				.concatMap(postId -> insights(postId, token, harvest))
				.then(Mono.fromSupplier(() -> harvest.finish(request.trackedPostIds())));
	}

	private Mono<Void> ownersMediaPage(HarvestRequest request, String afterCursor, HarvestInProgress harvest) {
		Instant windowStart = request.trackingWindowStart();
		return harvest.call(OwnerReads.MEDIA, api.withOwnerToken(request.platformAccountId() + "/media",
						OwnerReads.media(windowStart, pageSize, afterCursor), request.ownerToken()))
				.flatMap(harvest::readWithOwnerToken)
				.flatMap(media -> {
					boolean pastWindow = harvest.addPostsInWindow(media, windowStart, OwnerReads.MEDIA);
					Optional<String> nextCursor = text(media.at("/paging/cursors/after"));
					if (pastWindow || media.path("data").isEmpty() || media.at("/paging/next").isMissingNode()
							|| nextCursor.isEmpty()) {
						harvest.listedTheWholeWindow = true;
						return Mono.empty();
					}
					return ownersMediaPage(request, nextCursor.get(), harvest);
				});
	}

	/**
	 * One Post's lifetime Insights, as Private Data. Meta refusing them for this Post alone (a Post from before the
	 * account became a professional one, for example) leaves the Post without Private Data.
	 */
	private Mono<Void> insights(String postId, Secret token, HarvestInProgress harvest) {
		return harvest.call(OwnerReads.INSIGHTS, api.withOwnerToken(postId + "/insights", OwnerReads.insights(), token))
				.flatMap(answer -> {
					if (answer.refused() && !answer.error().isTokenInvalid()) {
						log.warn("Instagram gave no Insights for Post {}: error code {}, subcode {}", postId,
								answer.error().code(), answer.error().subcode());
						return Mono.empty();
					}
					return harvest.readWithOwnerToken(answer);
				})
				.doOnNext(insights -> harvest.posts.add(
						harvest.ownersPayload(OwnerReads.INSIGHTS, DataLabel.PRIVATE, postId, insights)))
				.then();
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
		/** Business Discovery's tokens: once Meta rejects Instagram's own, the rest of the Harvest uses Facebook's. */
		private final InstagramGraphApi.SystemUserTokens systemUserTokens = api.systemUserTokens();
		private final List<CallCost> calls = new ArrayList<>();
		private final List<HarvestedPayload> posts = new ArrayList<>();
		private HarvestedPayload account;
		private boolean stoppedAtRateLimit;
		private boolean listedTheWholeWindow;
		private boolean ownerTokenRejected;

		HarvestInProgress(RateLimitCounter rateLimit) {
			this.rateLimit = rateLimit;
		}

		/**
		 * Makes the call if the Rate Limit allows it and passes Meta's reported usage on. Once refused, by the counter
		 * or by Meta itself, makes no call at all and stays empty. A Rate Limit refusal from Meta ends the Harvest
		 * here; any other answer, refused or not, is the caller's to read.
		 */
		Mono<Answer> call(String endpoint, Mono<Answer> request) {
			return Mono.defer(() -> stoppedAtRateLimit ? Mono.<Boolean>empty() : rateLimit.charge(CALL_COST))
					.flatMap(allowed -> {
						if (!allowed) {
							stoppedAtRateLimit = true;
							return Mono.empty();
						}
						calls.add(new CallCost(endpoint, CALL_COST));
						return request.flatMap(this::reported);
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

		/**
		 * A Business Discovery answer: an unknown username fails with {@link PlatformAccountNotFoundException}; any
		 * other refusal fails the Harvest.
		 */
		Mono<JsonNode> readDiscovery(Answer answer) {
			if (!answer.refused()) {
				return Mono.justOrEmpty(answer.body());
			}
			Error error = answer.error();
			if (InstagramGraphApi.isUnknownUsername(error)) {
				return Mono.error(new PlatformAccountNotFoundException(InstagramGraphApi.DISPLAY_NAME));
			}
			return Mono.error(error.failure(InstagramGraphApi.DISPLAY_NAME,
					InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES));
		}

		/**
		 * An answer to the owner's token: the token refused or lacking a permission fails with
		 * {@link AuthorizationRejectedException}; any other refusal fails the Harvest.
		 */
		Mono<JsonNode> readWithOwnerToken(Answer answer) {
			if (!answer.refused()) {
				return Mono.justOrEmpty(answer.body());
			}
			Error error = answer.error();
			if (error.isCredentialRefused()) {
				return Mono.error(new AuthorizationRejectedException(InstagramGraphApi.DISPLAY_NAME));
			}
			return Mono.error(error.failure(InstagramGraphApi.DISPLAY_NAME,
					InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES));
		}

		/** Adds the Posts of one page of media inside the window; true once a Post is older than the window. */
		boolean addPostsInWindow(JsonNode media, Instant windowStart, String endpoint) {
			for (JsonNode post : media.path("data")) {
				if (publishedBefore(post, windowStart)) {
					return true;
				}
				text(post.path("id")).ifPresent(id -> posts.add(
						ownerTokenUsed(endpoint) ? ownersPayload(endpoint, DataLabel.PUBLIC, id, post)
								: publicPayload(endpoint, id, post)));
			}
			return false;
		}

		private boolean ownerTokenUsed(String endpoint) {
			return !BusinessDiscovery.ENDPOINT.equals(endpoint);
		}

		List<String> listedPostIds() {
			return posts.stream().map(HarvestedPayload::platformPostId).toList();
		}

		/** Meta refused the owner's token: what it read is dropped, the calls made stay counted. */
		void startOverWithoutTheOwnersToken() {
			ownerTokenRejected = true;
			account = null;
			posts.clear();
			listedTheWholeWindow = false;
		}

		HarvestedPayload publicPayload(String endpoint, String platformPostId, JsonNode content) {
			return new HarvestedPayload(platformPostId, DataLabel.PUBLIC, endpoint, api.version(), clock.instant(),
					content.toString());
		}

		HarvestedPayload ownersPayload(String endpoint, DataLabel label, String platformPostId, JsonNode content) {
			return new HarvestedPayload(platformPostId, label, endpoint, api.version(), clock.instant(),
					content.toString(), true);
		}

		/**
		 * Neither listing can read one Post by its id: a Tracked Post is gone when a listing that reached past the
		 * window, unstopped, left it out.
		 */
		Harvest finish(List<String> trackedPostIds) {
			List<String> gone = List.of();
			if (listedTheWholeWindow && !stoppedAtRateLimit) {
				Set<String> listed = new HashSet<>(listedPostIds());
				gone = trackedPostIds.stream().filter(id -> !listed.contains(id)).toList();
			}
			return new Harvest(account, posts, calls, stoppedAtRateLimit, gone, ownerTokenRejected);
		}
	}
}
