package com.harvester.socialmediaharvester.client;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;

/**
 * The HTTP client's logging of Platform calls, at DEBUG: method, URL, headers and the answer's status, with the
 * credentials masked as {@code ****}: the {@code Authorization} and {@code X-goog-api-key} headers and the
 * {@code access_token}, {@code key} and {@code appsecret_proof} query parameters.
 */
public class RedactingHttpLogFilter implements ExchangeFilterFunction {

	private static final Logger log = LoggerFactory.getLogger(RedactingHttpLogFilter.class);

	private static final List<String> SECRET_HEADERS = List.of(HttpHeaders.AUTHORIZATION, "X-goog-api-key");
	private static final List<String> SECRET_QUERY_PARAMS = List.of("access_token", "key", "appsecret_proof");

	@Override
	public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
		if (!log.isDebugEnabled()) {
			return next.exchange(request);
		}
		String call = request.method() + " " + redact(request.url());
		log.debug("HTTP {} headers={}", call, redact(request.headers()));
		return next.exchange(request)
				.doOnNext(response -> log.debug("HTTP {} answered {}", call, response.statusCode().value()));
	}

	static String redact(URI url) {
		MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(url).build().getQueryParams();
		if (query.isEmpty()) {
			return url.toString();
		}
		MultiValueMap<String, String> masked = new LinkedMultiValueMap<>();
		query.forEach((name, values) -> masked.put(name, isSecretQueryParam(name) ? masks(values) : values));
		return UriComponentsBuilder.fromUri(url).replaceQueryParams(masked).build().toUriString();
	}

	static Map<String, List<String>> redact(HttpHeaders headers) {
		return headers.headerSet().stream()
				.collect(Collectors.toMap(Map.Entry::getKey,
						header -> isSecretHeader(header.getKey()) ? masks(header.getValue()) : header.getValue(),
						(first, second) -> first, LinkedHashMap::new));
	}

	private static boolean isSecretHeader(String name) {
		return SECRET_HEADERS.stream().anyMatch(name::equalsIgnoreCase);
	}

	private static boolean isSecretQueryParam(String name) {
		return SECRET_QUERY_PARAMS.contains(name.toLowerCase(Locale.ROOT));
	}

	private static List<String> masks(List<String> values) {
		return values.stream().map(value -> Secret.MASK).toList();
	}
}
