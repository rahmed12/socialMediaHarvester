package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.codec.autoconfigure.CodecsAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webclient.autoconfigure.WebClientAutoConfiguration;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.PlatformCalls;

import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

/**
 * Under {@code local}, every Platform client built from Spring's builder is answered from recordings; under
 * {@code dev} the clients are built without that bean and call the real Platforms.
 */
class RecordedResponsesConfigTest {

	private static final PlatformCalls CALLS = new PlatformCalls(0, 1, 5);

	private final ApplicationContextRunner app = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, CodecsAutoConfiguration.class,
					WebClientAutoConfiguration.class))
			.withUserConfiguration(HttpClientConfig.class, RecordedResponsesConfig.class);

	@Test
	void underLocalAPlatformClientIsAnsweredFromTheRecordings() {
		app.withPropertyValues("spring.profiles.active=local").run(started -> {
			WebClient youTube = CALLS.webClientBuilder(started.getBean(WebClient.Builder.class))
					.baseUrl("https://www.googleapis.com/youtube/v3").build();

			StepVerifier.create(youTube.get()
							.uri(uri -> uri.path("/channels").queryParam("forHandle", "{handle}").build("@NBA"))
							.retrieve().bodyToMono(JsonNode.class))
					.assertNext(answer -> assertThat(answer.at("/items/0/id").asString())
							.isEqualTo("UCWJ2lWNubArHWmf3FIHbfcQ"))
					.verifyComplete();
		});
	}

	@Test
	void underDevThePlatformClientsAreBuiltWithoutTheRecordings() {
		app.withPropertyValues("spring.profiles.active=dev").run(started -> {
			assertThat(started).hasSingleBean(WebClient.Builder.class);
			assertThat(started).doesNotHaveBean(RecordedResponsesConfig.RECORDED_PLATFORM_RESPONSES);
		});
	}

	@Test
	void underDevAPlatformCallIsSentOut() {
		app.withPropertyValues("spring.profiles.active=dev").run(started -> {
			WebClient nowhere = CALLS.webClientBuilder(started.getBean(WebClient.Builder.class))
					.baseUrl("http://localhost:1").build();

			StepVerifier.create(nowhere.get().uri("/channels").retrieve().bodyToMono(String.class))
					.expectErrorSatisfies(failure -> assertThat(failure.getMessage()).doesNotContain("No recording"))
					.verify(Duration.ofSeconds(10));
		});
	}
}
