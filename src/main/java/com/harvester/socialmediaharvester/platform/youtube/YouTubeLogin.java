package com.harvester.socialmediaharvester.platform.youtube;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.MissingPermissionsException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.OwnerTokens;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.PlatformUser;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;

/**
 * Connect YouTube: Google OAuth asking for the YouTube Data and Analytics read scopes, plus the owner's Google id
 * and name, who granted the Authorization. The owner then picks among the channels their Google account manages.
 */
@Component
public class YouTubeLogin implements PlatformLogin {

	private static final Logger log = LoggerFactory.getLogger(YouTubeLogin.class);

	/** Each scope an Authorization needs, worded as Google's consent page shows it. */
	private static final Map<String, String> REQUIRED_PERMISSIONS = requiredPermissions();
	private static final List<String> IDENTITY_SCOPES = List.of("openid", "profile");

	/** At most this many channels per {@code channels.list} page, YouTube's own maximum. */
	private static final String CHANNELS_PER_PAGE = "50";

	private final YouTubeLoginSettings settings;
	private final PlatformCalls calls;
	private final WebClient google;
	private final YouTubeDataApi dataApi;
	private final Clock clock;

	public YouTubeLogin(YouTubeSettings dataSettings, YouTubeLoginSettings settings, WebClient.Builder webClients,
			Clock clock) {
		this.settings = settings;
		this.calls = dataSettings.calls();
		this.google = calls.webClientBuilder(webClients).build();
		this.dataApi = new YouTubeDataApi(dataSettings, webClients);
		this.clock = clock;
	}

	private static Map<String, String> requiredPermissions() {
		Map<String, String> permissions = new LinkedHashMap<>();
		permissions.put("https://www.googleapis.com/auth/youtube.readonly", "View your YouTube account");
		permissions.put("https://www.googleapis.com/auth/yt-analytics.readonly",
				"View YouTube Analytics reports for your YouTube content");
		return permissions;
	}

	/** Asks for a refresh token ({@code access_type=offline}) and shows the consent page every time. */
	@Override
	public URI consentPage(URI returnAddress, String state) {
		requireClient();
		String scopes = Stream.concat(IDENTITY_SCOPES.stream(), REQUIRED_PERMISSIONS.keySet().stream())
				.collect(Collectors.joining(" "));
		return UriComponentsBuilder.fromUriString(settings.consentPageUrl())
				.queryParam("client_id", "{clientId}")
				.queryParam("redirect_uri", "{returnAddress}")
				.queryParam("response_type", "code")
				.queryParam("scope", "{scopes}")
				.queryParam("access_type", "offline")
				.queryParam("prompt", "{prompt}")
				.queryParam("state", "{state}")
				.encode()
				.buildAndExpand(settings.clientId(), returnAddress, scopes, "consent select_account", state)
				.toUri();
	}

	@Override
	public Mono<PlatformGrant> finish(String code, URI returnAddress, RateLimitCounter rateLimit) {
		return Mono.fromRunnable(this::requireClient)
				.then(Mono.defer(() -> tokensFor(code, returnAddress)))
				.flatMap(this::withEveryRequiredPermission)
				.flatMap(tokens -> grantedBy(tokens).flatMap(owner -> channels(tokens, rateLimit)
						.map(channels -> new PlatformGrant(owner, ownerTokens(tokens), channels))))
				.onErrorMap(YouTubeLogin::isCallFailure,
						failure -> new PlatformCallFailedException(YouTubeDataApi.DISPLAY_NAME, failure));
	}

	/** Google's refresh: a new access token; Google keeps the refresh token, so the answer has none. */
	@Override
	public Mono<OwnerTokens> refresh(Secret refreshToken) {
		return Mono.fromRunnable(this::requireClient)
				.then(Mono.defer(() -> calls.call(google.post()
						.uri(settings.tokenUrl())
						.body(BodyInserters.fromFormData("grant_type", "refresh_token")
								.with("refresh_token", refreshToken.reveal())
								.with("client_id", settings.clientId())
								.with("client_secret", settings.clientSecret().reveal()))
						.retrieve()
						.bodyToMono(TokenResponse.class))))
				.map(this::ownerTokens)
				.onErrorMap(YouTubeLogin::isInvalidGrant,
						rejected -> new AuthorizationRejectedException(YouTubeDataApi.DISPLAY_NAME))
				.onErrorMap(YouTubeLogin::isCallFailure,
						failure -> new PlatformCallFailedException(YouTubeDataApi.DISPLAY_NAME, failure));
	}

	/**
	 * Google's revocation endpoint, with the token in the form body rather than the address. Revoking a refresh
	 * token withdraws the whole grant; Google answers a token it no longer accepts with 400 {@code invalid_token},
	 * which counts as revoked.
	 */
	@Override
	public Mono<Void> revoke(Secret token) {
		return Mono.defer(() -> calls.call(google.post()
				.uri(settings.revokeUrl())
				.body(BodyInserters.fromFormData("token", token.reveal()))
				.retrieve()
				.toBodilessEntity()))
				.then()
				.onErrorResume(YouTubeLogin::isInvalidToken, alreadyRevoked -> Mono.empty())
				.onErrorMap(YouTubeLogin::isCallFailure,
						failure -> new PlatformCallFailedException(YouTubeDataApi.DISPLAY_NAME, failure));
	}

	/** Google could not be reached, did not answer in time, or answered with an error. */
	private static boolean isCallFailure(Throwable failure) {
		return failure instanceof WebClientException || failure instanceof TimeoutException;
	}

	private static boolean isInvalidToken(Throwable failure) {
		return failure instanceof WebClientResponseException.BadRequest badRequest
				&& badRequest.getResponseBodyAsString().contains("\"invalid_token\"");
	}

	/** Google answers a revoked or expired refresh token with 400 {@code {"error": "invalid_grant"}}. */
	private static boolean isInvalidGrant(Throwable failure) {
		return failure instanceof WebClientResponseException.BadRequest badRequest
				&& badRequest.getResponseBodyAsString().contains("\"invalid_grant\"");
	}

	private void requireClient() {
		if (!settings.hasClient()) {
			throw new IllegalStateException("Set " + YouTubeLoginSettings.CLIENT_ID_VARIABLE + " and "
					+ YouTubeLoginSettings.CLIENT_SECRET_VARIABLE + " to connect YouTube channels");
		}
	}

	private Mono<TokenResponse> tokensFor(String code, URI returnAddress) {
		// A retry helps only if the first request never reached Google; if it did, the retry gets invalid_grant (passed
		// on at once), and RFC 6749 §4.1.2 says Google SHOULD then revoke the tokens already issued for this code.
		return calls.call(google.post()
				.uri(settings.tokenUrl())
				.body(BodyInserters.fromFormData("grant_type", "authorization_code")
						.with("code", code)
						.with("redirect_uri", returnAddress.toString())
						.with("client_id", settings.clientId())
						.with("client_secret", settings.clientSecret().reveal()))
				.retrieve()
				.bodyToMono(TokenResponse.class));
	}

	private Mono<TokenResponse> withEveryRequiredPermission(TokenResponse tokens) {
		Set<String> granted = tokens.grantedScopes();
		List<String> missing = REQUIRED_PERMISSIONS.entrySet().stream()
				.filter(permission -> !granted.contains(permission.getKey()))
				.map(Map.Entry::getValue)
				.toList();
		if (missing.isEmpty()) {
			return Mono.just(tokens);
		}
		return withdrawn(tokens).then(Mono.error(new MissingPermissionsException(missing)));
	}

	/**
	 * A grant refused for missing permissions becomes no Authorization, so Google is asked to withdraw it: the owner
	 * isn't left with a half grant listed under their Google account. If Google can't be asked, the refusal stands.
	 */
	private Mono<Void> withdrawn(TokenResponse tokens) {
		String token = tokens.refreshToken() != null ? tokens.refreshToken() : tokens.accessToken();
		return revoke(new Secret(token)).onErrorResume(PlatformCallFailedException.class, failure -> {
			log.warn("Could not withdraw a YouTube grant refused for missing permissions: {}", failure.getMessage());
			return Mono.empty();
		});
	}

	private Mono<PlatformUser> grantedBy(TokenResponse tokens) {
		return calls.call(google.get()
				.uri(settings.userInfoUrl())
				.header(HttpHeaders.AUTHORIZATION, tokens.bearer())
				.retrieve()
				.bodyToMono(UserInfo.class))
				.map(user -> new PlatformUser(user.sub(), user.name() == null ? user.sub() : user.name()));
	}

	/** {@code channels.list?mine=true}, every page: the channels the owner's Google account manages. */
	private Mono<List<GrantableAccount>> channels(TokenResponse tokens, RateLimitCounter rateLimit) {
		return channelsAfter(new Secret(tokens.accessToken()), rateLimit, null, new ArrayList<>());
	}

	private Mono<List<GrantableAccount>> channelsAfter(Secret accessToken, RateLimitCounter rateLimit,
			String pageToken, List<GrantableAccount> channels) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("part", "snippet");
		query.put("mine", "true");
		query.put("maxResults", CHANNELS_PER_PAGE);
		if (pageToken != null) {
			query.put("pageToken", pageToken);
		}
		return dataApi.chargedList("channels", query, MyChannels.class, accessToken, rateLimit)
				.flatMap(page -> {
					channels.addAll(page.accounts());
					return page.nextPageToken() == null ? Mono.just(channels)
							: channelsAfter(accessToken, rateLimit, page.nextPageToken(), channels);
				});
	}

	private OwnerTokens ownerTokens(TokenResponse tokens) {
		return new OwnerTokens(new Secret(tokens.accessToken()),
				tokens.refreshToken() == null ? null : new Secret(tokens.refreshToken()),
				clock.instant().plus(Duration.ofSeconds(tokens.expiresIn())));
	}

	/** Google's token answer; {@code scope} lists the scopes the owner actually granted, space-separated. */
	record TokenResponse(@JsonProperty("access_token") String accessToken,
			@JsonProperty("refresh_token") String refreshToken, @JsonProperty("expires_in") long expiresIn,
			String scope) {

		Set<String> grantedScopes() {
			return scope == null ? Set.of() : Set.copyOf(Arrays.asList(scope.trim().split("\\s+")));
		}

		String bearer() {
			return "Bearer " + accessToken;
		}

		@Override
		public String toString() {
			return "TokenResponse[accessToken=" + Secret.MASK + ", refreshToken=" + Secret.MASK + ", expiresIn="
					+ expiresIn + ", scope=" + scope + "]";
		}
	}

	record UserInfo(String sub, String name) {
	}

	record MyChannels(List<Channel> items, String nextPageToken) {

		List<GrantableAccount> accounts() {
			return items == null ? List.of() : items.stream().map(Channel::account).toList();
		}
	}

	record Channel(String id, Snippet snippet) {

		/** Named by its {@code @handle} when it has one, otherwise by its title. */
		GrantableAccount account() {
			if (snippet == null) {
				return new GrantableAccount(id, id);
			}
			String handle = snippet.customUrl();
			return new GrantableAccount(id, handle != null && !handle.isBlank() ? handle : snippet.title());
		}
	}

	record Snippet(String title, String customUrl) {
	}
}
