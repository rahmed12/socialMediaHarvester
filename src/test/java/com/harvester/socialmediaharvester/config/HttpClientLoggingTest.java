package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.MockResponse;
import reactor.test.StepVerifier;

/** HTTP client logging shows each Platform call without the credentials it carries. */
@AppTest
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "logging.level.com.harvester.socialmediaharvester=DEBUG")
class HttpClientLoggingTest {

	private static final String BEARER_TOKEN = "bearer-token-not-for-logs";
	private static final String GOOGLE_API_KEY = "google-api-key-not-for-logs";
	private static final String ACCESS_TOKEN = "access-token-not-for-logs";
	private static final String QUERY_KEY = "query-key-not-for-logs";
	private static final String APP_SECRET_PROOF = "app-secret-proof-not-for-logs";

	@Autowired
	WebClient.Builder webClients;

	@Autowired
	PlatformApiStub platformApi;

	@Test
	void logsThePlatformCallWithItsCredentialsMasked(CapturedOutput output) {
		assertCallLoggedMasked(webClients.clone(), output);
	}

	@Test
	void aPlatformsTimedWebClientStillLogsWithCredentialsMasked(CapturedOutput output) {
		assertCallLoggedMasked(
				new PlatformCalls(0, Duration.ofMillis(1), Duration.ofSeconds(5)).webClientBuilder(webClients), output);
	}

	private void assertCallLoggedMasked(WebClient.Builder platformClients, CapturedOutput output) {
		platformApi.enqueue(new MockResponse.Builder().code(200).body("{}").build());

		StepVerifier.create(platformClients.baseUrl(platformApi.baseUrl()).build()
				.get().uri("/v3/videos?part=snippet&key={key}&access_token={token}&appsecret_proof={proof}", QUERY_KEY,
						ACCESS_TOKEN, APP_SECRET_PROOF)
				.header("Authorization", "Bearer " + BEARER_TOKEN)
				.header("X-goog-api-key", GOOGLE_API_KEY)
				.retrieve().toBodilessEntity())
				.expectNextCount(1)
				.verifyComplete();

		String logs = output.getAll();
		for (String shown : new String[] { "GET", "/v3/videos", "part=snippet", "key=****", "access_token=****",
				"appsecret_proof=****" }) {
			assertThat(logs.contains(shown)).as("the logs show %s", shown).isTrue();
		}
		for (String secret : new String[] { BEARER_TOKEN, GOOGLE_API_KEY, ACCESS_TOKEN, QUERY_KEY, APP_SECRET_PROOF }) {
			assertThat(logs.contains(secret)).as("a credential appears in the logs").isFalse();
		}
	}
}
