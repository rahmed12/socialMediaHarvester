package com.harvester.socialmediaharvester.platform.instagram;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Answer;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Error;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * Calls to the Meta Graph API through our own Instagram professional account, with the System User token (a System
 * Credential), made by the shared {@link MetaGraphApi}: the token in the {@code Authorization} header, the
 * {@code appsecret_proof} when the app secret is set, and Meta's reported usage with every answer.
 */
class InstagramGraphApi {

	static final String DISPLAY_NAME = "Instagram";

	/** The Pages the System User can see, each with its linked Instagram professional account, if any. */
	static final String PAGES_ENDPOINT = "me/accounts";

	private static final Logger log = LoggerFactory.getLogger(InstagramGraphApi.class);

	private static final int UNKNOWN_USER = 110;
	private static final int UNKNOWN_USERNAME_SUBCODE = 2207013;

	/** Never {@code access_token}: the Pages' own tokens are not needed. */
	private static final String PAGES_FIELDS = "name,instagram_business_account";
	private static final String CREDENTIAL_NOT_SET = "set " + InstagramSettings.DISCOVERY_ACCOUNT_VARIABLE + " and "
			+ InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES;

	private final InstagramSettings settings;
	private final MetaGraphApi graph;
	/** The discovery account found through the Pages, kept for the app's lifetime once found. */
	private final AtomicReference<String> foundDiscoveryAccount = new AtomicReference<>();

	InstagramGraphApi(InstagramSettings settings, WebClient.Builder webClients) {
		this.settings = settings;
		this.graph = new MetaGraphApi(DISPLAY_NAME, settings.baseUrl(), settings.apiVersion(), settings.appSecret(),
				settings.calls(), webClients);
	}

	/** The shared Graph API calls, for the Platform Login. */
	MetaGraphApi graph() {
		return graph;
	}

	/** The Graph API version every call names, such as {@code v27.0}. */
	String version() {
		return graph.version();
	}

	/**
	 * Our own Instagram professional account, through which Business Discovery looks up other accounts:
	 * {@value InstagramSettings#DISCOVERY_ACCOUNT_VARIABLE} when it is set, with no call made; else the one account
	 * linked to a Page the System User can see ({@code GET /me/accounts}, every page of it), each call made through
	 * {@code charged} so it counts against the Rate Limit. Found once and kept for the app's lifetime; a failure is
	 * not kept. Fails with {@link SystemCredentialFailedException} when no System User token is set, Meta refuses
	 * them, or not exactly one account is linked; empty when {@code charged} makes no call.
	 *
	 * @param charged makes one call once the Rate Limit allows it, passing Meta's reported usage on
	 */
	Mono<String> discoveryAccountId(SystemUserTokens tokens, UnaryOperator<Mono<Answer>> charged) {
		return Mono.defer(() -> {
			if (!settings.hasSystemCredential()) {
				return Mono.error(new SystemCredentialFailedException(DISPLAY_NAME, CREDENTIAL_NOT_SET));
			}
			if (InstagramSettings.isSet(settings.discoveryAccountId())) {
				return Mono.just(settings.discoveryAccountId());
			}
			String found = foundDiscoveryAccount.get();
			if (found != null) {
				return Mono.just(found);
			}
			return linkedAccounts(tokens, charged, null, new ArrayList<>()).flatMap(this::theOnlyLinkedAccount);
		});
	}

	/** Every Page the System User can see that has a linked Instagram professional account, page by page. */
	private Mono<List<LinkedAccount>> linkedAccounts(SystemUserTokens tokens, UnaryOperator<Mono<Answer>> charged,
			String afterCursor, List<LinkedAccount> linked) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("fields", PAGES_FIELDS);
		if (afterCursor != null) {
			query.put("after", afterCursor);
		}
		return charged.apply(Mono.defer(() -> graph.get(PAGES_ENDPOINT, query, tokens.current())))
				.flatMap(answer -> {
					if (tokens.fallBackFrom(answer)) {
						return linkedAccounts(tokens, charged, afterCursor, linked);
					}
					if (answer.refused()) {
						return Mono.error(answer.error().failure(DISPLAY_NAME,
								InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES));
					}
					JsonNode body = answer.body();
					for (JsonNode page : body.path("data")) {
						String accountId = text(page.at("/instagram_business_account/id"));
						if (accountId != null) {
							linked.add(new LinkedAccount(text(page.path("name")), accountId));
						}
					}
					String nextCursor = text(body.at("/paging/cursors/after"));
					if (body.at("/paging/next").isMissingNode() || nextCursor == null) {
						return Mono.just(linked);
					}
					return linkedAccounts(tokens, charged, nextCursor, linked);
				});
	}

	private Mono<String> theOnlyLinkedAccount(List<LinkedAccount> linked) {
		if (linked.isEmpty()) {
			return Mono.error(new SystemCredentialFailedException(DISPLAY_NAME, CREDENTIAL_NOT_SET
					+ "; no Page the System User can see has a linked Instagram professional account: give the System"
					+ " User access to that Page in Meta Business Settings"));
		}
		if (linked.size() > 1) {
			String accounts = linked.stream()
					.map(account -> account.pageName() + " (Instagram id " + account.accountId() + ")")
					.collect(Collectors.joining(", "));
			return Mono.error(new SystemCredentialFailedException(DISPLAY_NAME, "the System User can see more than "
					+ "one Instagram professional account linked to a Page: " + accounts + "; set "
					+ InstagramSettings.DISCOVERY_ACCOUNT_VARIABLE + " to the one Business Discovery should use"));
		}
		LinkedAccount account = linked.get(0);
		foundDiscoveryAccount.set(account.accountId());
		log.info("Instagram found its discovery account {} through the Page {}", account.accountId(),
				account.pageName());
		return Mono.just(account.accountId());
	}

	/**
	 * {@code GET /<discoveryAccountId>?fields=<fields>}. An error Meta answers with is an {@link Answer} too, so its
	 * reported usage is kept; fails with {@link PlatformCallFailedException} when Meta can't be reached or keeps
	 * failing.
	 */
	Mono<Answer> discover(String discoveryAccountId, String fields, SystemUserTokens tokens) {
		return Mono.defer(() -> graph.get(discoveryAccountId, Map.of("fields", fields), tokens.current()));
	}

	/** A fresh ladder of System User tokens, for one Harvest or one lookup. */
	SystemUserTokens systemUserTokens() {
		return new SystemUserTokens(settings.systemUserTokens());
	}

	/**
	 * The System User tokens Business Discovery tries, in order: Instagram's own, then Facebook's. Once Meta rejects
	 * one, the rest of the Harvest or lookup uses the next.
	 */
	static final class SystemUserTokens {

		private final Deque<Secret> left;

		SystemUserTokens(List<Secret> tokens) {
			this.left = new ArrayDeque<>(tokens);
		}

		/** The token in use; {@code null} with none set. */
		Secret current() {
			return left.peekFirst();
		}

		/**
		 * Whether Meta rejecting the token in use (invalid, expired or lacking a permission) moved on to the next
		 * one, so the call is worth making again.
		 */
		boolean fallBackFrom(Answer answer) {
			if (!answer.refused() || !answer.error().isCredentialRefused() || left.size() < 2) {
				return false;
			}
			left.removeFirst();
			log.warn("Meta rejected Instagram's System User token with error code {}; falling back to Facebook's",
					answer.error().code());
			return true;
		}
	}

	/**
	 * {@code GET /<path>?<query>} with the owner's Page token, for an Authorized Handle. Fails with
	 * {@link PlatformCallFailedException} when Meta can't be reached or keeps failing.
	 */
	Mono<Answer> withOwnerToken(String path, Map<String, String> query, Secret ownerToken) {
		return graph.get(path, query, ownerToken);
	}

	/** Code 110 with subcode 2207013: no professional account has this username. */
	static boolean isUnknownUsername(Error error) {
		return error.code() == UNKNOWN_USER && error.subcode() == UNKNOWN_USERNAME_SUBCODE;
	}

	private static String text(JsonNode node) {
		return node.isString() && !node.stringValue().isEmpty() ? node.stringValue() : null;
	}

	/** A Page the System User can see and the Instagram professional account linked to it. */
	private record LinkedAccount(String pageName, String accountId) {
	}
}
