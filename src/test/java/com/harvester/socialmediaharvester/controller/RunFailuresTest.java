package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;

import mockwebserver3.MockResponse;

/**
 * How a Collection Run ends when its Platform fails: temporary errors are retried and then end the run Failed, a
 * Rate Limit refusal ends it Partial, and a lasting problem with the Handle makes it a Stopped Handle.
 */
@AppTest
@ExtendWith(OutputCaptureExtension.class)
class RunFailuresTest {

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Test
	void aTemporaryErrorIsRetriedAndTheRunCompletes() {
		long handle = nbaHandle();
		platformApi.enqueue(answer(503));
		platformApi.enqueue(answer(500));
		queueTheNbaHarvest();

		CollectionRun run = manualRuns.run(signedInAs(Role.ADMIN), handle);

		assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED);
		assertThat(run.postsCollected()).isEqualTo(3);
	}

	@Test
	void aTemporaryErrorThatOutlastsTheRetriesEndsTheRunFailedAndTheHandleStaysActive(CapturedOutput output) {
		long handle = nbaHandle();
		int attempts = youTubeSettings.calls().maxRetries() + 1;
		for (int attempt = 0; attempt < attempts; attempt++) {
			platformApi.enqueue(answer(503));
		}
		int requestsBefore = platformApi.requestsReceived();

		WebTestClient admin = signedInAs(Role.ADMIN);
		assertThat(manualRuns.run(admin, handle).status()).isEqualTo(CollectionRunStatus.FAILED);

		assertThat(platformApi.requestsReceived() - requestsBefore).isEqualTo(attempts);
		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.status").isEqualTo("ACTIVE");
		assertThat(output.getOut().contains(youTubeSettings.apiKey().reveal())).as("the API key is not logged")
				.isFalse();
	}

	@Test
	void anErrorThatIsNotTemporaryIsNotRetriedAndTheLogSaysWhy(CapturedOutput output) {
		long handle = nbaHandle();
		platformApi.enqueue(answer(400, """
				{"error": {"code": 400, "message": "Invalid value for the id parameter.",
				 "errors": [{"message": "Invalid value for the id parameter.", "domain": "youtube.parameter",
				 "reason": "invalidParameter"}]}}"""));
		int requestsBefore = platformApi.requestsReceived();

		assertThat(manualRuns.run(signedInAs(Role.ADMIN), handle).status()).isEqualTo(CollectionRunStatus.FAILED);

		assertThat(platformApi.requestsReceived() - requestsBefore).isEqualTo(1);
		assertThat(output.getOut()).contains("PlatformCallFailedException: YouTube API call failed; caused by "
				+ "java.lang.IllegalStateException: YouTube answered 400, reason invalidParameter: "
				+ "Invalid value for the id parameter.");
		assertThat(output.getOut().contains(youTubeSettings.apiKey().reveal())).as("the API key is not logged")
				.isFalse();
	}

	@Test
	void youTubeRefusingACallForItsRateLimitEndsTheRunPartialNotFailed() {
		long handle = nbaHandle();
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueue(answer(403, QUOTA_EXCEEDED));
		int requestsBefore = platformApi.requestsReceived();

		assertThat(manualRuns.run(signedInAs(Role.ADMIN), handle).status()).isEqualTo(CollectionRunStatus.PARTIAL);

		assertThat(platformApi.requestsReceived() - requestsBefore).as("a refusal is not retried").isEqualTo(2);
	}

	@Test
	void aChannelYouTubeNoLongerHasMakesTheHandleStoppedAndKeepsItsHistory() {
		long handle = nbaHandle();
		WebTestClient admin = signedInAs(Role.ADMIN);
		queueTheNbaHarvest();
		manualRuns.run(admin, handle);
		platformApi.enqueueRecorded("youtube/channels-by-id.json", ignored -> NO_CHANNEL);

		assertThat(manualRuns.run(admin, handle).status()).isEqualTo(CollectionRunStatus.FAILED);

		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.status").isEqualTo("STOPPED");
		admin.get().uri("/api/handles", handle).exchange()
				.expectBody().jsonPath("$[0].status").isEqualTo("STOPPED");
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(2);
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(3);
	}

	@Test
	void aStoppedHandleTakesNoManualRunUntilRestarted() {
		long handle = stoppedHandle();
		int requestsBefore = platformApi.requestsReceived();

		signedInAs(Role.OPERATOR).post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("handleId", handle)).exchange()
				.expectStatus().isEqualTo(409)
				.expectBody().jsonPath("$.detail").isEqualTo("This Handle is stopped; restart it first");

		assertThat(platformApi.requestsReceived()).as("no call to YouTube").isEqualTo(requestsBefore);
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "OPERATOR", "ADMIN" })
	void operatorsAndAdminsRestartAStoppedHandle(Role role) {
		long handle = stoppedHandle();
		WebTestClient client = signedInAs(role);

		client.post().uri("/api/handles/{id}/restart", handle).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.status").isEqualTo("ACTIVE");

		queueTheNbaHarvest();
		assertThat(manualRuns.run(client, handle).status()).isEqualTo(CollectionRunStatus.COMPLETED);
	}

	@Test
	void viewersMayNotRestartAStoppedHandle() {
		long handle = stoppedHandle();

		signedInAs(Role.VIEWER).post().uri("/api/handles/{id}/restart", handle).exchange()
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
		signedInAs(Role.ADMIN).get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.status").isEqualTo("STOPPED");
	}

	@Test
	void restartingAHandleThatDoesNotExistIsNotFound() {
		signedInAs(Role.OPERATOR).post().uri("/api/handles/{id}/restart", 999).exchange()
				.expectStatus().isNotFound();
	}

	private static final String NO_CHANNEL = """
			{"kind": "youtube#channelListResponse", "pageInfo": {"totalResults": 0, "resultsPerPage": 5}}""";

	/** YouTube's documented answer once its daily Rate Limit is used up. */
	private static final String QUOTA_EXCEEDED = """
			{"error": {"code": 403, "message": "The request cannot be completed because you have exceeded your quota.",
			 "errors": [{"message": "The request cannot be completed because you have exceeded your quota.",
			 "domain": "youtube.quota", "reason": "quotaExceeded"}]}}""";

	private long stoppedHandle() {
		long handle = nbaHandle();
		platformApi.enqueueRecorded("youtube/channels-by-id.json", ignored -> NO_CHANNEL);
		manualRuns.run(signedInAs(Role.ADMIN), handle);
		return handle;
	}

	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}

	private long nbaHandle() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		return HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
	}

	private void queueTheNbaHarvest() {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
	}

	private static MockResponse answer(int status) {
		return answer(status, "{}");
	}

	private static MockResponse answer(int status, String body) {
		return new MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body)
				.build();
	}
}
