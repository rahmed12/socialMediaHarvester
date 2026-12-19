package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.codec.autoconfigure.CodecsAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webclient.autoconfigure.WebClientAutoConfiguration;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.platform.youtube.YouTubeConfig;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeWebClients;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

/**
 * Under {@code local}, a Platform client bean is answered from recordings; under {@code dev} the same bean sends
 * its calls out over the network.
 */
class RecordedResponsesConfigTest {

	private final PlatformApiStub platformApi = new PlatformApiStub();

	private final ApplicationContextRunner app = new ApplicationContextRunner()
			.withInitializer(new ConfigDataApplicationContextInitializer())
			.withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, CodecsAutoConfiguration.class,
					WebClientAutoConfiguration.class))
			.withBean(Clock.class, Clock::systemUTC)
			.withUserConfiguration(HttpClientConfig.class, RecordedResponsesConfig.class, YouTubeConfig.class);

	@AfterEach
	void stopTheStub() {
		platformApi.close();
	}

	@Test
	void underLocalYouTubesClientIsAnsweredFromTheRecordings() {
		app.withPropertyValues("spring.profiles.active=local").run(started -> {
			StepVerifier.create(nbaChannel(started.getBean(YouTubeWebClients.class).dataApi())
							.retrieve().bodyToMono(JsonNode.class))
					.assertNext(answer -> assertThat(answer.at("/items/0/id").asString())
							.isEqualTo("UCWJ2lWNubArHWmf3FIHbfcQ"))
					.verifyComplete();
			assertThat(platformApi.requestsReceived()).isZero();
		});
	}

	@Test
	void underLocalTheRecordingsAreDecodedWithBootsCodecSettings() {
		app.withPropertyValues("spring.profiles.active=local", "spring.http.codecs.max-in-memory-size=16B")
				.run(started -> StepVerifier.create(nbaChannel(started.getBean(YouTubeWebClients.class).dataApi())
								.retrieve().bodyToMono(JsonNode.class))
						.expectErrorSatisfies(failure -> assertThat(failure)
								.hasRootCauseInstanceOf(DataBufferLimitException.class))
						.verify(Duration.ofSeconds(5)));
	}

	@Test
	void underDevYouTubesClientSendsItsCallOut() {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");

		app.withPropertyValues("spring.profiles.active=dev", YouTubeSettings.PREFIX + ".base-url="
				+ platformApi.baseUrl()).run(started -> {
					assertThat(started).doesNotHaveBean(RecordedResponsesConfig.RECORDED_PLATFORM_RESPONSES);
					StepVerifier.create(nbaChannel(started.getBean(YouTubeWebClients.class).dataApi())
									.retrieve().bodyToMono(JsonNode.class))
							.assertNext(answer -> assertThat(answer.at("/items/0/id").asString())
									.isEqualTo("UCWJ2lWNubArHWmf3FIHbfcQ"))
							.verifyComplete();
					RecordedRequest sent = platformApi.takeRequest();
					assertThat(sent.getUrl().encodedPath()).isEqualTo("/channels");
				});
	}

	private static WebClient.RequestHeadersSpec<?> nbaChannel(WebClient dataApi) {
		return dataApi.get().uri(uri -> uri.path("/channels").queryParam("part", "id")
				.queryParam("forHandle", "{handle}").build("@NBA"));
	}
}
