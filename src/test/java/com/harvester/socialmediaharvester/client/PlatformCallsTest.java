package com.harvester.socialmediaharvester.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import com.harvester.socialmediaharvester.support.PlatformApiStub;

import io.netty.handler.timeout.ReadTimeoutException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import mockwebserver3.MockResponse;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** A Platform's {@code WebClient} carries the Platform's timeout, so even a call made without retries times out. */
class PlatformCallsTest {

	private static final PlatformCalls CALLS = new PlatformCalls(3, 1, 1);

	private final PlatformApiStub platformApi = new PlatformApiStub();

	@AfterEach
	void stopStub() {
		platformApi.close();
	}

	@Test
	void theBackoffIsInMillisecondsAndTheTimeoutInSeconds() {
		PlatformCalls calls = new PlatformCalls(3, 2000, 30);

		assertThat(calls.firstBackoff()).isEqualTo(Duration.ofSeconds(2));
		assertThat(calls.timeout()).isEqualTo(Duration.ofSeconds(30));
	}

	@Test
	void zeroIsAllowedForTheBackoffButNotTheTimeout() {
		try (ValidatorFactory validation = Validation.buildDefaultValidatorFactory()) {
			Validator validator = validation.getValidator();

			assertThat(validator.validate(new PlatformCalls(0, 0, 1))).isEmpty();
			assertThat(validator.validate(new PlatformCalls(0, 0, 0)))
					.extracting(violation -> violation.getPropertyPath().toString())
					.containsExactly("timeoutSeconds");
		}
	}

	@Test
	void aZeroFirstBackoffRetriesAtOnce() {
		PlatformCalls calls = new PlatformCalls(2, 0, 1);
		AtomicInteger attempts = new AtomicInteger();

		StepVerifier.create(calls.call(Mono.defer(() -> attempts.incrementAndGet() < 3
				? Mono.error(new TimeoutException())
				: Mono.just("answer"))))
				.expectNext("answer")
				.verifyComplete();
		assertThat(attempts).hasValue(3);
	}

	@Test
	void aCallMadeWithoutPlatformCallsStillTimesOut() {
		platformApi.enqueue(new MockResponse.Builder().code(200).body("{}").headersDelay(5, TimeUnit.SECONDS).build());
		WebClient platform = CALLS.webClientBuilder(WebClient.builder()).baseUrl(platformApi.baseUrl()).build();

		StepVerifier.create(platform.get().uri("/slow").retrieve().bodyToMono(String.class))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(WebClientRequestException.class);
					assertThat(failure.getCause()).isInstanceOf(ReadTimeoutException.class);
				})
				.verify(Duration.ofSeconds(3));
		assertThat(platformApi.requestsReceived()).isEqualTo(1);
	}
}
