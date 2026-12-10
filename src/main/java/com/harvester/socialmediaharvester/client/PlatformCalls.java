package com.harvester.socialmediaharvester.client;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import io.netty.channel.ChannelOption;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.util.retry.Retry;

/**
 * One Platform's call settings: every call times out after {@code timeoutSeconds}, and {@link #call} retries a
 * temporary failure (a 5xx answer, a timeout, a network error) up to {@code maxRetries} times, backing off each time.
 */
public record PlatformCalls(@PositiveOrZero int maxRetries, @Positive long firstBackoffMillis,
		@Positive int timeoutSeconds) {

	/** The wait before the first retry; each later one waits longer. */
	public Duration firstBackoff() {
		return Duration.ofMillis(firstBackoffMillis);
	}

	/** How long one attempt may take, and the WebClient's connect and response timeout. */
	public Duration timeout() {
		return Duration.ofSeconds(timeoutSeconds);
	}

	/**
	 * The call with retries; it fails with the last failure once they are used up.
	 * Each attempt still gets {@link #timeout()} in all: the WebClient's is per wait, which a slow trickle outlasts.
	 */
	public <T> Mono<T> call(Mono<T> request) {
		return request.timeout(timeout())
				.retryWhen(Retry.backoff(maxRetries, firstBackoff())
						.filter(PlatformCalls::isTemporary)
						.onRetryExhaustedThrow((spec, signal) -> signal.failure()));
	}

	/**
	 * A copy of Spring's WebClient builder whose clients wait at most {@link #timeout()} to connect and per read.
	 * Its own connector replaces Boot's, whose {@code spring.http.clients.*} timeouts would win; filters carry over.
	 */
	public WebClient.Builder webClientBuilder(WebClient.Builder springBuilder) {
		HttpClient timed = HttpClient.create()
				.option(ChannelOption.CONNECT_TIMEOUT_MILLIS, Math.toIntExact(timeout().toMillis()))
				.responseTimeout(timeout());
		return springBuilder.clone().clientConnector(new ReactorClientHttpConnector(timed));
	}

	private static boolean isTemporary(Throwable failure) {
		return failure instanceof TimeoutException
				|| failure instanceof WebClientRequestException
				|| (failure instanceof WebClientResponseException answer && answer.getStatusCode().is5xxServerError());
	}
}
