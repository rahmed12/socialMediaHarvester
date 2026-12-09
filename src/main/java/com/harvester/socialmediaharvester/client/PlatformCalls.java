package com.harvester.socialmediaharvester.client;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import io.netty.channel.ChannelOption;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.util.retry.Retry;

/**
 * How one Platform's API calls are made, from its settings file. Every call made with the Platform's
 * {@linkplain #webClientBuilder WebClients} gets {@code timeout}. A call safe to repeat opts into retries through
 * {@link #call}: a temporary failure (a 5xx answer, a timeout, a network error) is tried again up to
 * {@code maxRetries} times, waiting {@code firstBackoff} and then longer each time. Any other failure, a Rate Limit
 * refusal included, is passed on at once.
 */
public record PlatformCalls(@PositiveOrZero int maxRetries, @NotNull Duration firstBackoff,
		@NotNull Duration timeout) {

	/**
	 * The call with retries, each attempt given {@code timeout} in all (the WebClient's timeout is per wait, so a
	 * slow trickle of an answer could outlast it); it fails with the last failure once the retries are used up.
	 */
	public <T> Mono<T> call(Mono<T> request) {
		return request.timeout(timeout)
				.retryWhen(Retry.backoff(maxRetries, firstBackoff)
						.filter(PlatformCalls::isTemporary)
						.onRetryExhaustedThrow((spec, signal) -> signal.failure()));
	}

	/**
	 * A copy of Spring's {@code WebClient} builder, keeping its customizations such as redacted logging, whose
	 * clients wait at most {@code timeout} to connect and for each part of an answer. Every call made with them
	 * times out, whether or not it goes through {@link #call}. Each Platform's {@code @Configuration} builds the
	 * Platform's {@code WebClient}s with it, so its API classes only ever get finished ones.
	 * It replaces Spring Boot's auto-configured client connector (with its {@code spring.http.clients.*} default
	 * timeouts and shared Reactor resources) with its own Reactor Netty {@code HttpClient}, so {@code timeout} wins;
	 * filters added by {@code WebClientCustomizer}s, such as redacted logging, still carry over.
	 */
	public WebClient.Builder webClientBuilder(WebClient.Builder springBuilder) {
		HttpClient timed = HttpClient.create()
				.option(ChannelOption.CONNECT_TIMEOUT_MILLIS, Math.toIntExact(timeout.toMillis()))
				.responseTimeout(timeout);
		return springBuilder.clone().clientConnector(new ReactorClientHttpConnector(timed));
	}

	private static boolean isTemporary(Throwable failure) {
		return failure instanceof TimeoutException
				|| failure instanceof WebClientRequestException
				|| (failure instanceof WebClientResponseException answer && answer.getStatusCode().is5xxServerError());
	}
}
