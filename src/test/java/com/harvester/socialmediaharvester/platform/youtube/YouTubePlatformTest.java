package com.harvester.socialmediaharvester.platform.youtube;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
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

	private final YouTubeWebClients webClients = YouTubeHarvesterContractTest.webClientsFor(settings, youTubeApi);

	private final YouTubePlatform youTube = new YouTubePlatform(settings,
			YouTubeHarvesterContractTest.analyticsSettingsFor(youTubeApi.baseUrl()), webClients,
			Clock.systemUTC(),
			new YouTubeLogin(settings, YouTubeLoginTest.loginSettings(youTubeApi), webClients, Clock.systemUTC()),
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

		StepVerifier.create(youTube.lookUpAccountId("@NBA", FakeRateLimitCounter.unlimited()))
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
	void theLookupIsChargedOneUnit() {
		youTubeApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		StepVerifier.create(youTube.lookUpAccountId("@NBA", rateLimit)).expectNextCount(1).verifyComplete();

		assertThat(rateLimit.charged()).containsExactly(1);
	}

	@Test
	void noLookupIsMadeWhenTheRateLimitHasNoRoom() {
		StepVerifier.create(youTube.lookUpAccountId("@NBA", FakeRateLimitCounter.allowing(0)))
				.expectError(PlatformRateLimitReachedException.class)
				.verify();

		assertThat(youTubeApi.requestsReceived()).as("calls made to YouTube").isZero();
	}

	@Test
	void withoutAnApiKeyTheLookupFailsAsAFailedSystemCredentialNamingTheVariable() {
		YouTubeSettings withoutKey = new YouTubeSettings(true, settings.baseUrl(), new Secret(""), 14, null,
				YouTubeHarvesterContractTest.CALLS, null);
		YouTubeWebClients withoutKeyClients = YouTubeHarvesterContractTest.webClientsFor(withoutKey, youTubeApi);
		YouTubePlatform youTubeWithoutKey = new YouTubePlatform(withoutKey,
				YouTubeHarvesterContractTest.analyticsSettingsFor(youTubeApi.baseUrl()), withoutKeyClients,
				Clock.systemUTC(), new YouTubeLogin(withoutKey, YouTubeLoginTest.loginSettings(youTubeApi),
						withoutKeyClients, Clock.systemUTC()),
				YouTubeHarvesterContractTest.SCHEDULING, YouTubeHarvesterContractTest.RETENTION);

		StepVerifier.create(youTubeWithoutKey.lookUpAccountId("@NBA", FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.isInstanceOf(SystemCredentialFailedException.class)
						.hasMessageContaining(YouTubeSettings.API_KEY_VARIABLE))
				.verify();
		assertThat(youTubeApi.requestsReceived()).as("calls made to YouTube").isZero();
	}

	@Test
	void anUnknownHandleResolvesToNothing() {
		youTubeApi.enqueueRecorded("youtube/channels-for-handle-unknown.json");

		StepVerifier.create(youTube.lookUpAccountId("@no-such-handle-anywhere", FakeRateLimitCounter.unlimited()))
				.verifyComplete();
	}

	@Test
	void aFailingApiIsReportedAsAFailedPlatformCall() {
		youTubeApi.enqueue(new MockResponse.Builder().code(503).body("{}").build());

		StepVerifier.create(youTube.lookUpAccountId("@NBA", FakeRateLimitCounter.unlimited()))
				.expectError(PlatformCallFailedException.class)
				.verify();
	}
}
