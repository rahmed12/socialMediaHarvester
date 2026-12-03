package com.harvester.socialmediaharvester.platform.youtube;

import java.util.Map;

import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;

import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;

import reactor.core.publisher.Mono;

/** Calls to the YouTube Data API v3, with the API key (a System Credential) in a header, never in the URL. */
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
	 * {@code GET /<resource>} with these query parameters, read as {@code answerType}. Fails with
	 * {@link PlatformCallFailedException} when YouTube can't be reached or answers with an error.
	 */
	<T> Mono<T> list(String resource, Map<String, String> query, Class<T> answerType) {
		return dataApi.get()
				.uri(uri -> {
					uri.path("/" + resource);
					query.keySet().forEach(name -> uri.queryParam(name, "{" + name + "}"));
					return uri.build(query);
				})
				.header(API_KEY_HEADER, settings.apiKey().reveal())
				.retrieve()
				.bodyToMono(answerType)
				.onErrorMap(WebClientException.class,
						failure -> new PlatformCallFailedException(DISPLAY_NAME, failure));
	}
}
