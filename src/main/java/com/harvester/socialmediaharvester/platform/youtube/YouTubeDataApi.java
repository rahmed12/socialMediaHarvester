package com.harvester.socialmediaharvester.platform.youtube;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;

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

	private final YouTubeSettings settings;
	private final WebClient dataApi;

	YouTubeDataApi(YouTubeSettings settings, WebClient.Builder webClients) {
		this.settings = settings;
		this.dataApi = webClients.clone().baseUrl(settings.baseUrl()).build();
	}

	/**
	 * {@code GET /<resource>} with these query parameters, read as {@code answerType}, with the API key. Fails with
	 * {@link PlatformCallFailedException} when YouTube can't be reached or answers with an error.
	 */
	<T> Mono<T> list(String resource, Map<String, String> query, Class<T> answerType) {
		return list(resource, query, answerType, null);
	}

	/**
	 * Like {@link #list(String, Map, Class)}, but with the owner's token when one is given. Fails with
	 * {@link AuthorizationRejectedException} when YouTube refuses that token.
	 */
	<T> Mono<T> list(String resource, Map<String, String> query, Class<T> answerType, Secret ownerToken) {
		return dataApi.get()
				.uri(uri -> {
					uri.path("/" + resource);
					query.keySet().forEach(name -> uri.queryParam(name, "{" + name + "}"));
					return uri.build(query);
				})
				.headers(headers -> credential(headers, ownerToken))
				.retrieve()
				.bodyToMono(answerType)
				.onErrorMap(failure -> ownerToken != null && failure instanceof WebClientResponseException.Unauthorized,
						rejected -> new AuthorizationRejectedException(DISPLAY_NAME))
				.onErrorMap(WebClientException.class,
						failure -> new PlatformCallFailedException(DISPLAY_NAME, failure));
	}

	private void credential(HttpHeaders headers, Secret ownerToken) {
		if (ownerToken != null) {
			headers.setBearerAuth(ownerToken.reveal());
		}
		else {
			headers.set(API_KEY_HEADER, settings.apiKey().reveal());
		}
	}
}
