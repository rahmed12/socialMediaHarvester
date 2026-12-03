package com.harvester.socialmediaharvester.platform.youtube;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/** The YouTube Handle lookup, against recorded {@code channels.list?forHandle} responses. */
class YouTubePlatformTest {

	private static final String API_KEY = "youtube-api-key-for-lookup-test";

	private final PlatformApiStub youTubeApi = new PlatformApiStub();

	private final YouTubeSettings settings =
			new YouTubeSettings(true, youTubeApi.baseUrl() + "/youtube/v3", new Secret(API_KEY), 14, null,
					YouTubeHarvesterContractTest.CALLS, null);

	private final YouTubePlatform youTube = new YouTubePlatform(settings,
			YouTubeHarvesterContractTest.analyticsSettingsFor(youTubeApi.baseUrl()), WebClient.builder(),
			Clock.systemUTC(),
			new YouTubeLogin(settings, YouTubeLoginTest.loginSettings(youTubeApi), WebClient.builder(),
					Clock.systemUTC()),
			YouTubeHarvesterContractTest.SCHEDULING, YouTubeHarvesterContractTest.RETENTION);

	@AfterEach
	void stopStub() {
		youTubeApi.close();
	}

	@Test
	void isFoundByTheKeyYoutube() {
		assertThat(youTube.key()).isEqualTo("youtube");
		assertThat(youTube.displayName()).isEqualTo("YouTube");
	}

	@Test
	void resolvesAKnownHandleToItsChannelIdWithTheApiKey() throws InterruptedException {
		youTubeApi.enqueueRecorded("youtube/channels-for-handle-known.json");

		StepVerifier.create(youTube.lookUpAccountId("@NBA"))
				.expectNext("UCWJ2lWNubArHWmf3FIHbfcQ")
				.verifyComplete();

		RecordedRequest request = youTubeApi.takeRequest();
		assertThat(request.getUrl().encodedPath()).isEqualTo("/youtube/v3/channels");
		assertThat(request.getUrl().queryParameter("forHandle")).isEqualTo("@NBA");
		assertThat(request.getUrl().queryParameter("part")).isEqualTo("id");
		// Compared as a boolean, so a failure never prints the key.
		assertThat(API_KEY.equals(request.getHeaders().get("X-goog-api-key"))).as("the API key is sent").isTrue();
	}

	@Test
	void anUnknownHandleResolvesToNothing() {
		youTubeApi.enqueueRecorded("youtube/channels-for-handle-unknown.json");

		StepVerifier.create(youTube.lookUpAccountId("@no-such-handle-anywhere"))
				.verifyComplete();
	}

	@Test
	void aFailingApiIsReportedAsAFailedPlatformCall() {
		youTubeApi.enqueue(new MockResponse.Builder().code(503).body("{}").build());

		StepVerifier.create(youTube.lookUpAccountId("@NBA"))
				.expectError(PlatformCallFailedException.class)
				.verify();
	}
}
