package com.harvester.socialmediaharvester.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import com.harvester.socialmediaharvester.support.PlatformApiStub;

import io.netty.handler.timeout.ReadTimeoutException;
import mockwebserver3.MockResponse;
import reactor.test.StepVerifier;

/** A Platform's {@code WebClient} carries the Platform's timeout, so even a call made without retries times out. */
class PlatformCallsTest {

	private static final PlatformCalls CALLS = new PlatformCalls(3, Duration.ofMillis(1), Duration.ofMillis(500));

	private final PlatformApiStub platformApi = new PlatformApiStub();

	@AfterEach
	void stopStub() {
		platformApi.close();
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
