package com.harvester.socialmediaharvester.platform.youtube;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.harvester.socialmediaharvester.client.PlatformErrorText;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls to the YouTube Data API v3, with the API key (a System Credential) in a header, never in the URL, or with
 * the owner's token of an Authorized Handle.
 */
class YouTubeDataApi {

	static final String DISPLAY_NAME = "YouTube";
	static final String VERSION = "v3";
	/** Every {@code list} call costs one unit of YouTube's daily Rate Limit. */
	static final int LIST_COST = 1;

	private static final String API_KEY_HEADER = "X-goog-api-key";
	private static final List<String> RATE_LIMIT_REASONS =
			List.of("quotaExceeded", "rateLimitExceeded", "userRateLimitExceeded");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final YouTubeSettings settings;
	private final WebClient dataApi;

	YouTubeDataApi(YouTubeSettings settings, WebClient.Builder webClients) {
		this.settings = settings;
		this.dataApi = settings.calls().webClientBuilder(webClients).baseUrl(settings.baseUrl()).build();
	}

	/**
	 * {@code GET /<resource>} with these query parameters, read as {@code answerType}, with the API key, retrying
	 * temporary failures as YouTube's settings say. Fails with {@link PlatformRateLimitReachedException} when
	 * YouTube refuses the call for its Rate Limit, with {@link SystemCredentialFailedException}, making no call, when
	 * the API key isn't set, and with {@link PlatformCallFailedException} when it can't be reached or answers with
	 * another error.
	 */
	<T> Mono<T> list(String resource, Map<String, String> query, Class<T> answerType) {
		return list(resource, query, answerType, null);
	}

	/**
	 * Like {@link #list(String, Map, Class)}, but with the owner's token when one is given. Fails with
	 * {@link AuthorizationRejectedException} when YouTube refuses that token.
	 */
	<T> Mono<T> list(String resource, Map<String, String> query, Class<T> answerType, Secret ownerToken) {
		if (lacksApiKey(ownerToken)) {
			return Mono.error(noApiKey());
		}
		Mono<T> request = dataApi.get()
				.uri(uri -> {
					uri.path("/" + resource);
					query.keySet().forEach(name -> uri.queryParam(name, "{" + name + "}"));
					return uri.build(query);
				})
				.headers(headers -> credential(headers, ownerToken))
				.retrieve()
				.bodyToMono(answerType);
		return settings.calls().call(request)
				.onErrorMap(failure -> ownerToken != null && isUnauthorized(failure),
						rejected -> new AuthorizationRejectedException(DISPLAY_NAME))
				.onErrorMap(YouTubeDataApi::isRateLimitRefusal,
						failure -> new PlatformRateLimitReachedException(DISPLAY_NAME))
				.onErrorMap(failure -> failure instanceof WebClientException || failure instanceof TimeoutException,
						YouTubeDataApi::callFailed);
	}

	/**
	 * A call that failed, saying why when YouTube answered: its status, its error reason and its message (only when
	 * {@link PlatformErrorText} finds it safe to log).
	 */
	static PlatformCallFailedException callFailed(Throwable failure) {
		if (!(failure instanceof WebClientResponseException answer)) {
			return new PlatformCallFailedException(DISPLAY_NAME, failure);
		}
		JsonNode error = readJson(answer.getResponseBodyAsString()).path("error");
		String reason = PlatformErrorText.identifier(error.path("errors").path(0).path("reason").asString(""));
		String message = PlatformErrorText.message(error.path("message").asString(""));
		return new PlatformCallFailedException(DISPLAY_NAME, new IllegalStateException("YouTube answered "
				+ answer.getStatusCode().value() + ", reason " + (reason.isEmpty() ? "none" : reason)
				+ (message.isEmpty() ? "" : ": " + message), answer));
	}

	private static JsonNode readJson(String text) {
		try {
			return JSON.readTree(text);
		}
		catch (JacksonException ex) {
			return JSON.missingNode();
		}
	}

	/**
	 * Like {@link #list(String, Map, Class, Secret)}, once {@code rateLimit} allows its {@link #LIST_COST}. Fails
	 * with {@link PlatformRateLimitReachedException}, making no call, when the counter refuses.
	 */
	<T> Mono<T> chargedList(String resource, Map<String, String> query, Class<T> answerType, Secret ownerToken,
			RateLimitCounter rateLimit) {
		if (lacksApiKey(ownerToken)) {
			return Mono.error(noApiKey());
		}
		return rateLimit.charge(LIST_COST)
				.flatMap(allowed -> allowed ? list(resource, query, answerType, ownerToken)
						: Mono.error(new PlatformRateLimitReachedException(DISPLAY_NAME)));
	}

	/** A call without the owner's token needs the API key, which is set only once YouTube is used. */
	private boolean lacksApiKey(Secret ownerToken) {
		return ownerToken == null && !settings.hasApiKey();
	}

	private static SystemCredentialFailedException noApiKey() {
		return new SystemCredentialFailedException(DISPLAY_NAME, "set " + YouTubeSettings.API_KEY_VARIABLE);
	}

	private void credential(HttpHeaders headers, Secret ownerToken) {
		if (ownerToken != null) {
			headers.setBearerAuth(ownerToken.reveal());
		}
		else {
			headers.set(API_KEY_HEADER, settings.apiKey().reveal());
		}
	}

	/** YouTube answers 401 to an owner's token it no longer accepts. */
	static boolean isUnauthorized(Throwable failure) {
		return failure instanceof WebClientResponseException.Unauthorized;
	}

	/** YouTube answers 403 with one of these reasons, or 429, when a Rate Limit is reached. */
	static boolean isRateLimitRefusal(Throwable failure) {
		if (!(failure instanceof WebClientResponseException answer)) {
			return false;
		}
		if (answer.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
			return true;
		}
		String body = answer.getResponseBodyAsString();
		return answer.getStatusCode().value() == HttpStatus.FORBIDDEN.value()
				&& RATE_LIMIT_REASONS.stream().anyMatch(reason -> body.contains("\"" + reason + "\""));
	}
}
