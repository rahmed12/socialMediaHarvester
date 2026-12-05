package com.harvester.socialmediaharvester.client;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.client.MetaGraphApi.Answer;
import com.harvester.socialmediaharvester.exception.MissingPermissionsException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.PlatformUser;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * The shared Meta login (ADR 0004): Facebook Login for Business, which each Meta Platform's own Platform Login runs
 * with its own permissions. The code the owner comes back with becomes a long-lived user token, with the app secret
 * from {@value MetaGraphApi#APP_SECRET_VARIABLE} sent in the request body; the token is checked for every required
 * permission and then lists the owner's Pages. The Platform Login keeps the Page tokens it needs, never the user
 * token.
 */
public class MetaLogin {

	/** The variable holding the Meta app id, which is not a secret. */
	public static final String APP_ID_VARIABLE = "META_APP_ID";

	/** The Facebook Login for Business configuration both Meta logins fall back to without one of their own. */
	public static final String SHARED_CONFIG_ID_VARIABLE = "META_FLB_CONFIG_ID";

	private static final int PAGES_PER_CALL = 100;

	private final MetaGraphApi graph;
	private final String platformName;
	private final String appId;
	private final Secret appSecret;
	private final String consentPageUrl;
	private final String configId;

	/**
	 * @param graph the Platform's Graph API, whose app secret also adds the {@code appsecret_proof} to user calls
	 * @param consentPageUrl Meta's login dialog, such as {@code https://www.facebook.com/v27.0/dialog/oauth}
	 * @param configId the Facebook Login for Business configuration, which then decides the permissions asked for;
	 *        {@code null} or blank to ask for the permissions by name
	 */
	public MetaLogin(MetaGraphApi graph, String platformName, String appId, Secret appSecret, String consentPageUrl,
			String configId) {
		this.graph = graph;
		this.platformName = platformName;
		this.appId = appId;
		this.appSecret = appSecret;
		this.consentPageUrl = consentPageUrl;
		this.configId = configId;
	}

	/** Meta's login dialog asking for {@code permissions}, unless a login configuration names them. */
	public URI consentPage(URI returnAddress, String state, Set<String> permissions) {
		requireApp();
		UriComponentsBuilder consent = UriComponentsBuilder.fromUriString(consentPageUrl)
				.queryParam("client_id", "{appId}")
				.queryParam("redirect_uri", "{returnAddress}")
				.queryParam("response_type", "code")
				.queryParam("state", "{state}");
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("appId", appId);
		values.put("returnAddress", returnAddress);
		values.put("state", state);
		if (isSet(configId)) {
			consent.queryParam("config_id", "{configId}");
			values.put("configId", configId);
		}
		else {
			consent.queryParam("scope", "{scope}");
			values.put("scope", String.join(",", permissions));
		}
		return consent.encode().buildAndExpand(values).toUri();
	}

	/**
	 * Turns the code into the owner who granted it and their long-lived user token. Fails with
	 * {@link MissingPermissionsException} naming, as worded in {@code requiredPermissions}, each permission they
	 * didn't grant, with {@code PlatformRateLimitReachedException} when {@code rateLimit} refuses a Graph API read
	 * ({@link MetaGraphApi#charged}), and with {@link PlatformCallFailedException} when Meta can't be asked or
	 * refuses.
	 */
	public Mono<Owner> finish(String code, URI returnAddress, Map<String, String> requiredPermissions,
			RateLimitCounter rateLimit) {
		return Mono.fromRunnable(this::requireApp)
				.then(Mono.defer(() -> token(Map.of("client_id", appId, "client_secret", appSecret.reveal(),
						"redirect_uri", returnAddress.toString(), "code", code))))
				.flatMap(shortLived -> token(Map.of("grant_type", "fb_exchange_token", "client_id", appId,
						"client_secret", appSecret.reveal(), "fb_exchange_token", shortLived.reveal())))
				.flatMap(userToken -> withEveryPermission(userToken, requiredPermissions, rateLimit)
						.then(read("me", Map.of("fields", "id,name"), userToken, rateLimit))
						.map(me -> new Owner(new PlatformUser(me.path("id").asString(),
								me.path("name").asString(me.path("id").asString())), userToken)));
	}

	/**
	 * Every Page the owner manages ({@code me/accounts}), with {@code fields}, following Meta's cursors, each read
	 * charged to {@code rateLimit}.
	 */
	public Mono<List<JsonNode>> pages(Secret userToken, String fields, RateLimitCounter rateLimit) {
		return pagesAfter(userToken, fields, rateLimit, null, new ArrayList<>());
	}

	private Mono<List<JsonNode>> pagesAfter(Secret userToken, String fields, RateLimitCounter rateLimit,
			String afterCursor, List<JsonNode> pages) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("fields", fields);
		query.put("limit", Integer.toString(PAGES_PER_CALL));
		if (afterCursor != null) {
			query.put("after", afterCursor);
		}
		return read("me/accounts", query, userToken, rateLimit).flatMap(answer -> {
			answer.path("data").forEach(pages::add);
			String next = answer.at("/paging/cursors/after").asString(null);
			if (answer.at("/paging/next").isMissingNode() || next == null || answer.path("data").isEmpty()) {
				return Mono.just(pages);
			}
			return pagesAfter(userToken, fields, rateLimit, next, pages);
		});
	}

	/**
	 * The Meta user a deauthorize or Data Deletion Request callback is about, when Meta signed it with our app secret
	 * ({@link MetaSignedRequest}); the same id {@link #finish} records as who granted.
	 */
	public Optional<String> signedCallbackUser(String signedRequest) {
		return MetaSignedRequest.userOf(signedRequest, appSecret);
	}

	/**
	 * Whether Meta still accepts this Page token: one charged {@code GET /me?fields=id}. A token Meta calls invalid
	 * or short of a permission is not accepted; any other refusal fails with {@link PlatformCallFailedException}.
	 */
	public Mono<Boolean> stillAccepts(Secret pageToken, RateLimitCounter rateLimit) {
		return graph.charged(rateLimit, () -> graph.get("me", Map.of("fields", "id"), pageToken))
				.flatMap(answer -> {
					if (!answer.refused()) {
						return Mono.just(true);
					}
					return answer.error().isCredentialRefused() ? Mono.just(false) : body(answer).thenReturn(false);
				});
	}

	private Mono<Void> withEveryPermission(Secret userToken, Map<String, String> requiredPermissions,
			RateLimitCounter rateLimit) {
		return read("me/permissions", Map.of(), userToken, rateLimit).flatMap(answer -> {
			Set<String> granted = StreamSupport.stream(answer.path("data").spliterator(), false)
					.filter(permission -> "granted".equals(permission.path("status").asString(null)))
					.map(permission -> permission.path("permission").asString(null))
					.collect(Collectors.toSet());
			List<String> missing = requiredPermissions.entrySet().stream()
					.filter(permission -> !granted.contains(permission.getKey()))
					.map(Map.Entry::getValue)
					.toList();
			return missing.isEmpty() ? Mono.empty() : Mono.error(new MissingPermissionsException(missing));
		});
	}

	private Mono<Secret> token(Map<String, String> form) {
		return graph.requestToken(form)
				.flatMap(this::body)
				.map(answer -> answer.path("access_token").asString(null))
				.filter(MetaLogin::isSet)
				.switchIfEmpty(Mono.error(() -> refusal("the token request was answered without a token")))
				.map(Secret::new);
	}

	private Mono<JsonNode> read(String path, Map<String, String> query, Secret userToken,
			RateLimitCounter rateLimit) {
		return graph.charged(rateLimit, () -> graph.get(path, query, userToken)).flatMap(this::body);
	}

	private Mono<JsonNode> body(Answer answer) {
		if (answer.refused()) {
			return Mono.error(refusal("Meta answered " + answer.error().status() + " with error code "
					+ answer.error().code() + ", subcode " + answer.error().subcode()));
		}
		return Mono.justOrEmpty(answer.body());
	}

	private PlatformCallFailedException refusal(String what) {
		return new PlatformCallFailedException(platformName, new IllegalStateException("Meta login: " + what));
	}

	private void requireApp() {
		if (!isSet(appId) || appSecret == null || !isSet(appSecret.reveal())) {
			throw new IllegalStateException("Set " + APP_ID_VARIABLE + " and " + MetaGraphApi.APP_SECRET_VARIABLE
					+ " to connect " + platformName + " accounts");
		}
	}

	private static boolean isSet(String value) {
		return value != null && !value.isBlank();
	}

	/** Who granted the Authorizations, and their long-lived user token, which prints as {@value Secret#MASK}. */
	public record Owner(PlatformUser user, Secret userToken) {
	}
}
