package com.harvester.socialmediaharvester.platform.youtube;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;

import reactor.core.publisher.Mono;

/** Calls to the YouTube Data API v3, with the API key (a System Credential) in a header, never in the URL. */
class YouTubeDataApi {

	static final String DISPLAY_NAME = "YouTube";
	static final String VERSION = "v3";
	/** Every {@code list} call costs one unit of YouTube's daily Rate Limit. */
	static final int LIST_COST = 1;

	private static final String API_KEY_HEADER = "X-goog-api-key";
	private static final List<String> RATE_LIMIT_REASONS =
			List.of("quotaExceeded", "rateLimitExceeded", "userRateLimitExceeded");

	private final YouTubeSettings settings;
	private final WebClient dataApi;

	YouTubeDataApi(YouTubeSettings settings, WebClient.Builder webClients) {
		this.settings = settings;
		this.dataApi = webClients.clone().baseUrl(settings.baseUrl()).build();
	}

	/**
	 * {@code GET /<resource>} with these query parameters, read as {@code answerType}, retrying temporary failures
	 * as YouTube's settings say. Fails with {@link PlatformRateLimitReachedException} when YouTube refuses the call
	 * for its Rate Limit, and with {@link PlatformCallFailedException} when it can't be reached or answers with
	 * another error.
	 */
	<T> Mono<T> list(String resource, Map<String, String> query, Class<T> answerType) {
		Mono<T> request = dataApi.get()
				.uri(uri -> {
					uri.path("/" + resource);
					query.keySet().forEach(name -> uri.queryParam(name, "{" + name + "}"));
					return uri.build(query);
				})
				.header(API_KEY_HEADER, settings.apiKey().reveal())
				.retrieve()
				.bodyToMono(answerType);
		return settings.calls().call(request)
				.onErrorMap(YouTubeDataApi::isRateLimitRefusal,
						failure -> new PlatformRateLimitReachedException(DISPLAY_NAME))
				.onErrorMap(failure -> failure instanceof WebClientException || failure instanceof TimeoutException,
						failure -> new PlatformCallFailedException(DISPLAY_NAME, failure));
	}

	/** YouTube answers 403 with one of these reasons, or 429, when a Rate Limit is reached. */
	private static boolean isRateLimitRefusal(Throwable failure) {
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
