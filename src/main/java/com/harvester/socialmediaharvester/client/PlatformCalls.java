package com.harvester.socialmediaharvester.client;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * How one Platform's API calls are made, from its settings file: each attempt gets {@code timeout}, and a temporary
 * failure (a 5xx answer, a timeout, a network error) is tried again up to {@code maxRetries} times, waiting
 * {@code firstBackoff} and then longer each time. Any other failure, a Rate Limit refusal included, is passed on at
 * once.
 */
public record PlatformCalls(@PositiveOrZero int maxRetries, @NotNull Duration firstBackoff,
		@NotNull Duration timeout) {

	/** The call with its timeout and retries; it fails with the last failure once the retries are used up. */
	public <T> Mono<T> call(Mono<T> request) {
		return request.timeout(timeout)
				.retryWhen(Retry.backoff(maxRetries, firstBackoff)
						.filter(PlatformCalls::isTemporary)
						.onRetryExhaustedThrow((spec, signal) -> signal.failure()));
	}

	private static boolean isTemporary(Throwable failure) {
		return failure instanceof TimeoutException
				|| failure instanceof WebClientRequestException
				|| (failure instanceof WebClientResponseException answer && answer.getStatusCode().is5xxServerError());
	}
}
