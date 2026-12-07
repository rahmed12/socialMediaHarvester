package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/**
 * A Manual Run on an Authorized YouTube Handle: its Public Data is read with the owner's token, its Private Data
 * comes from the YouTube Analytics API, and the run is the Authorization's health check.
 */
@AppTest
class AuthorizedCollectionRunTest {

	private static final String TOP_PLAYS = "Xq8VlTnD2aA";
	private static final String ACCESS_TOKEN = "ya29.owner-access-token-for-run-test";
	private static final String REFRESHED_ACCESS_TOKEN = "ya29.fixture-owner-refreshed-access-token";
	private static final String REFRESH_TOKEN = "1//owner-refresh-token-for-run-test";
	private static final String API_KEY_HEADER = "X-goog-api-key";

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	CollectedRows collectedRows;

	private WebTestClient admin;

	@Test
	void publicDataIsReadWithTheOwnersTokenAndEveryRawPayloadRecordsTheAuthorization() throws InterruptedException {
		long handle = nbaHandle();
		long authorization = authorizationRows.authorize(handle, ACCESS_TOKEN, REFRESH_TOKEN,
				TestClock.START.plus(Duration.ofHours(1)));
		queueTheNbaHarvestWithPrivateData();

		long run = startRun(handle, "COMPLETED", 3);

		for (int call = 0; call < 5; call++) {
			RecordedRequest request = platformApi.takeRequest();
			assertThat(("Bearer " + ACCESS_TOKEN).equals(request.getHeaders().get("Authorization")))
					.as("call %d is made with the owner's token, not refreshed first", call).isTrue();
			assertThat(request.getHeaders().get(API_KEY_HEADER) == null).as("call %d sends no API key", call).isTrue();
		}
		String with = " authorization=" + authorization;
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).containsExactlyInAnyOrder(
						"PUBLIC channels.list post=null" + with,
						"PUBLIC videos.list post=" + TOP_PLAYS + with,
						"PUBLIC videos.list post=Lw3pQmZ7cFo" + with,
						"PUBLIC videos.list post=Rt5nYb0kJeU" + with,
						"PRIVATE reports.query post=" + TOP_PLAYS + with,
						"PRIVATE reports.query post=Lw3pQmZ7cFo" + with,
						"PRIVATE reports.query post=Rt5nYb0kJeU" + with))
				.verifyComplete();
	}

	@Test
	void privateMetricSnapshotsAreLifetimeAnalyticsLabelledPrivateAndPointAtTheAuthorization() {
		long handle = nbaHandle();
		long authorization = authorizationRows.authorize(handle, ACCESS_TOKEN, REFRESH_TOKEN,
				TestClock.START.plus(Duration.ofHours(1)));
		queueTheNbaHarvestWithPrivateData();

		long run = startRun(handle, "COMPLETED", 3);

		StepVerifier.create(collectedRows.labelledMetricSnapshotsOfPost(TOP_PLAYS))
				.assertNext(rows -> assertThat(rows).containsExactly(
						"run=" + run + " PRIVATE views=1530112 likes=40388 comments=2321 shares=5120 "
								+ "watchTimeSeconds=241280220 averageViewDurationSeconds=158 authorization="
								+ authorization,
						"run=" + run + " PUBLIC views=1523004 likes=40211 comments=2310 shares=null "
								+ "watchTimeSeconds=null averageViewDurationSeconds=null authorization="
								+ authorization))
				.verifyComplete();
	}

	@Test
	void anAnalyticsReportIsChargedToItsOwnQuotaBucket() {
		long handle = nbaHandle();
		authorizationRows.authorize(handle, ACCESS_TOKEN, REFRESH_TOKEN, TestClock.START.plus(Duration.ofHours(1)));
		queueTheNbaHarvestWithPrivateData();

		startRun(handle, "COMPLETED", 3);

		admin.get().uri("/api/rate-limits").exchange()
				.expectStatus().isOk()
				.expectBody()
				// The Handle lookup's unit, then the run's four.
				.jsonPath("$[?(@.bucket == 'data-api')].used").isEqualTo(List.of(5))
				.jsonPath("$[?(@.bucket == 'analytics-api')].used").isEqualTo(List.of(1));
		// The run's cost, which expected costs are compared with the main bucket's Rate Limit by, is the main bucket's.
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].cost").isEqualTo(4);
	}

	@Test
	void anAccessTokenExpiringWithinTheMarginIsRefreshedFirstAndTheRunStampsTheLastVerifiedTime()
			throws InterruptedException {
		long handle = nbaHandle();
		authorizationRows.authorize(handle, ACCESS_TOKEN, REFRESH_TOKEN, TestClock.START.plus(Duration.ofMinutes(1)));
		platformApi.enqueueRecorded("youtube/oauth-token-refreshed.json");
		queueTheNbaHarvestWithPrivateData();

		startRun(handle, "COMPLETED", 3);

		RecordedRequest refresh = platformApi.takeRequest();
		assertThat(refresh.getUrl().encodedPath()).isEqualTo("/google/token");
		assertThat(refresh.getBody().utf8().contains("grant_type=refresh_token")).as("a refresh grant").isTrue();
		RecordedRequest channel = platformApi.takeRequest();
		assertThat(("Bearer " + REFRESHED_ACCESS_TOKEN).equals(channel.getHeaders().get("Authorization")))
				.as("the run reads with the refreshed token").isTrue();
		StepVerifier.create(authorizationRows.activeAccessTokenIs(handle, REFRESHED_ACCESS_TOKEN))
				.assertNext(stored -> assertThat(stored)
						.as("the refreshed token is stored").isTrue())
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].lastVerifiedAt").isEqualTo("2026-01-01T00:00:00Z");
	}

	@Test
	void aRefreshGoogleRefusesWithInvalidGrantExpiresTheAuthorizationAndTheRunGoesOnWithTheApiKey()
			throws InterruptedException {
		long handle = nbaHandle();
		authorizationRows.authorize(handle, ACCESS_TOKEN, REFRESH_TOKEN, TestClock.START.plus(Duration.ofMinutes(1)));
		platformApi.enqueueRecordedError("youtube/oauth-token-invalid-grant.json", 400);
		queueTheNbaPublicData();

		long run = startRun(handle, "COMPLETED", 3);

		platformApi.takeRequest();
		for (int call = 0; call < 4; call++) {
			RecordedRequest request = platformApi.takeRequest();
			assertThat(request.getHeaders().get(API_KEY_HEADER)).as("call %d uses the API key", call).isNotNull();
			assertThat(request.getHeaders().get("Authorization") == null).as("call %d sends no token", call).isTrue();
		}
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(4)
						.allSatisfy(payload -> assertThat(payload).startsWith("PUBLIC").endsWith("authorization=null")))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("EXPIRED")
				.jsonPath("$[0].endedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[0].lastVerifiedAt").doesNotExist();
	}

	@Test
	void anOwnersTokenYouTubeRejectsDuringTheRunExpiresTheAuthorizationAndTheRunGoesOnWithPublicData() {
		long handle = nbaHandle();
		authorizationRows.authorize(handle, ACCESS_TOKEN, REFRESH_TOKEN, TestClock.START.plus(Duration.ofHours(1)));
		platformApi.enqueueRecordedError("youtube/error-invalid-credentials.json", 401);
		queueTheNbaPublicData();

		long run = startRun(handle, "COMPLETED", 3);

		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(4)
						.allSatisfy(payload -> assertThat(payload).startsWith("PUBLIC").endsWith("authorization=null")))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("EXPIRED");
	}

	private long nbaHandle() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long handle = HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		try {
			platformApi.takeRequest();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
		return handle;
	}

	private long startRun(long handle, String status, int postsCollected) {
		long run = manualRuns.run(admin, handle).id();
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].status").isEqualTo(status)
				.jsonPath("$[0].postsCollected").isEqualTo(postsCollected);
		return run;
	}

	private void queueTheNbaPublicData() {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
	}

	private void queueTheNbaHarvestWithPrivateData() {
		queueTheNbaPublicData();
		platformApi.enqueueRecorded("youtube/analytics-video-report.json");
	}
}
