package com.harvester.socialmediaharvester.platform.youtube;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.harvester.socialmediaharvester.client.PlatformLogin;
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

	/** Each scope an Authorization needs, worded as Google's consent page shows it. */
	private static final Map<String, String> REQUIRED_PERMISSIONS = requiredPermissions();
	private static final List<String> IDENTITY_SCOPES = List.of("openid", "profile");

	private final YouTubeLoginSettings settings;
	private final WebClient google;
	private final WebClient dataApi;
	private final Clock clock;

	public YouTubeLogin(YouTubeSettings dataSettings, YouTubeLoginSettings settings, WebClient.Builder webClients,
			Clock clock) {
		this.settings = settings;
		this.google = webClients.clone().build();
		this.dataApi = webClients.clone().baseUrl(dataSettings.baseUrl()).build();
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
	public Mono<PlatformGrant> finish(String code, URI returnAddress) {
		return Mono.fromRunnable(this::requireClient)
				.then(tokensFor(code, returnAddress))
				.flatMap(this::withEveryRequiredPermission)
				.flatMap(tokens -> grantedBy(tokens).flatMap(owner -> channels(tokens)
						.map(channels -> new PlatformGrant(owner, ownerTokens(tokens), channels))))
				.onErrorMap(WebClientException.class,
						failure -> new PlatformCallFailedException(YouTubeDataApi.DISPLAY_NAME, failure));
	}

	/** Google's refresh: a new access token; Google keeps the refresh token, so the answer has none. */
	@Override
	public Mono<OwnerTokens> refresh(Secret refreshToken) {
		return Mono.fromRunnable(this::requireClient)
				.then(google.post()
						.uri(settings.tokenUrl())
						.body(BodyInserters.fromFormData("grant_type", "refresh_token")
								.with("refresh_token", refreshToken.reveal())
								.with("client_id", settings.clientId())
								.with("client_secret", settings.clientSecret().reveal()))
						.retrieve()
						.bodyToMono(TokenResponse.class))
				.map(this::ownerTokens)
				.onErrorMap(YouTubeLogin::isInvalidGrant,
						rejected -> new AuthorizationRejectedException(YouTubeDataApi.DISPLAY_NAME))
				.onErrorMap(WebClientException.class,
						failure -> new PlatformCallFailedException(YouTubeDataApi.DISPLAY_NAME, failure));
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
		return google.post()
				.uri(settings.tokenUrl())
				.body(BodyInserters.fromFormData("grant_type", "authorization_code")
						.with("code", code)
						.with("redirect_uri", returnAddress.toString())
						.with("client_id", settings.clientId())
						.with("client_secret", settings.clientSecret().reveal()))
				.retrieve()
				.bodyToMono(TokenResponse.class);
	}

	private Mono<TokenResponse> withEveryRequiredPermission(TokenResponse tokens) {
		Set<String> granted = tokens.grantedScopes();
		List<String> missing = REQUIRED_PERMISSIONS.entrySet().stream()
				.filter(permission -> !granted.contains(permission.getKey()))
				.map(Map.Entry::getValue)
				.toList();
		return missing.isEmpty() ? Mono.just(tokens) : Mono.error(new MissingPermissionsException(missing));
	}

	private Mono<PlatformUser> grantedBy(TokenResponse tokens) {
		return google.get()
				.uri(settings.userInfoUrl())
				.header(HttpHeaders.AUTHORIZATION, tokens.bearer())
				.retrieve()
				.bodyToMono(UserInfo.class)
				.map(user -> new PlatformUser(user.sub(), user.name() == null ? user.sub() : user.name()));
	}

	/** {@code channels.list?mine=true}: the channels the owner's Google account manages. */
	private Mono<List<GrantableAccount>> channels(TokenResponse tokens) {
		return dataApi.get()
				.uri(uri -> uri.path("/channels").queryParam("part", "snippet").queryParam("mine", "true")
						.queryParam("maxResults", "50").build())
				.header(HttpHeaders.AUTHORIZATION, tokens.bearer())
				.retrieve()
				.bodyToMono(MyChannels.class)
				.map(MyChannels::accounts);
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

	record MyChannels(List<Channel> items) {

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
