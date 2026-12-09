package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.platform.instagram.InstagramSettings;
import com.harvester.socialmediaharvester.service.AuthorizationService;
import com.harvester.socialmediaharvester.service.PurgeService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/**
 * A Manual Run on an Authorized Instagram Handle: its media is read with the owner's Page token, each Post's lifetime
 * Insights become Private Metric Snapshots, and the run is the Authorization's health check. A Meta Authorization
 * becomes Revoked 30 days after it Expired, and a Revoked one deletes nothing.
 */
@AppTest
class AuthorizedInstagramRunTest {

	private static final String BUZZER_BEATER = "18047712345678901";
	private static final String PAGE_TOKEN = "owner-page-token-for-instagram-run-test";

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

	@Autowired
	AuthorizationService authorizations;

	@Autowired
	PurgeService purges;

	@Autowired
	TestClock clock;

	@Autowired
	InstagramSettings instagramSettings;

	private WebTestClient admin;

	@Test
	void privateMetricSnapshotsAreLifetimeInsightsLabelledPrivateAndPointAtTheAuthorization() {
		long handle = nbaHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();

		long run = startRun(handle, "COMPLETED");

		StepVerifier.create(collectedRows.labelledMetricSnapshotsOfPost(BUZZER_BEATER))
				.assertNext(rows -> assertThat(rows).containsExactly(
						"run=" + run + " PRIVATE views=2415870 likes=184301 comments=1534 shares=20417 "
								+ "watchTimeSeconds=null averageViewDurationSeconds=null authorization="
								+ authorization,
						"run=" + run + " PUBLIC views=null likes=184301 comments=1534 shares=null "
								+ "watchTimeSeconds=null averageViewDurationSeconds=null authorization="
								+ authorization))
				.verifyComplete();
	}

	@Test
	void eachInsightsMetricIsReadByItsNameSoOneMetaLeavesOutIsNotGivenRatherThanAnother() {
		long handle = nbaHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		platformApi.enqueueRecorded("instagram/owner-account.json");
		platformApi.enqueueRecorded("instagram/owner-media-page-1.json");
		platformApi.enqueueRecorded("instagram/owner-media-page-2.json");
		for (int post = 0; post < 4; post++) {
			platformApi.enqueueRecorded("instagram/media-insights.json",
					insights -> insights.replaceFirst(
							"(?s)\\{\\s*\"name\": \"views\".*?\\},\\s*(\\{\\s*\"name\")", "$1"));
		}

		long run = startRun(handle, "COMPLETED");

		StepVerifier.create(collectedRows.labelledMetricSnapshotsOfPost(BUZZER_BEATER))
				.assertNext(rows -> assertThat(rows).first().isEqualTo(
						"run=" + run + " PRIVATE views=null likes=184301 comments=1534 shares=20417 "
								+ "watchTimeSeconds=null averageViewDurationSeconds=null authorization="
								+ authorization))
				.verifyComplete();
	}

	@Test
	void everyCallIsMadeWithThePageTokenAndEveryRawPayloadRecordsTheAuthorization() throws InterruptedException {
		long handle = nbaHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();

		long run = startRun(handle, "COMPLETED");

		for (int call = 0; call < 7; call++) {
			RecordedRequest request = platformApi.takeRequest();
			assertThat(("Bearer " + PAGE_TOKEN).equals(request.getHeaders().get("Authorization")))
					.as("call %d is made with the owner's Page token", call).isTrue();
		}
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(9)
						.allSatisfy(payload -> assertThat(payload).endsWith(" authorization=" + authorization))
						.filteredOn(payload -> payload.startsWith("PRIVATE ig_media.insights")).hasSize(4))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].lastVerifiedAt").isEqualTo("2026-01-01T00:00:00Z");
	}

	@Test
	void anOAuthException190ExpiresTheAuthorizationAndTheRunGoesOnWithBusinessDiscovery()
			throws InterruptedException {
		long handle = nbaHandle();
		authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		platformApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		platformApi.enqueueRecorded("instagram/business-discovery-page-1.json");
		platformApi.enqueueRecorded("instagram/business-discovery-page-2.json");

		long run = startRun(handle, "COMPLETED");

		platformApi.takeRequest();
		for (int call = 0; call < 2; call++) {
			RecordedRequest request = platformApi.takeRequest();
			assertThat(("Bearer " + systemUserToken()).equals(request.getHeaders().get("Authorization")))
					.as("call %d is made with the System User token", call).isTrue();
		}
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(5)
						.allSatisfy(payload -> assertThat(payload).startsWith("PUBLIC").endsWith("authorization=null")))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("EXPIRED")
				.jsonPath("$[0].endedAt").isEqualTo("2026-01-01T00:00:00Z");
	}

	@Test
	void anExpiredMetaAuthorizationBecomesRevokedAfterThirtyDaysWithoutAskingMeta() {
		long handle = nbaHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		authorizationRows.expire(authorization, TestClock.START);
		platformApi.reset();

		clock.setInstant(TestClock.START.plus(Duration.ofDays(30)).minusSeconds(1));
		StepVerifier.create(authorizations.revokeLongExpired()).expectNext(0L).verifyComplete();
		clock.setInstant(TestClock.START.plus(Duration.ofDays(30)));
		StepVerifier.create(authorizations.revokeLongExpired()).expectNext(1L).verifyComplete();

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("REVOKED");
		assertThat(platformApi.requestsReceived()).isZero();
	}

	@Test
	void aRevokedMetaAuthorizationDeletesNothingAtTheNextPurge() {
		long handle = nbaHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();
		long run = startRun(handle, "COMPLETED");
		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().is2xxSuccessful();
		// Setup: what was collected before the purge, to compare with after it.
		List<String> collected = collectedRows.labelledMetricSnapshotsOfPost(BUZZER_BEATER).block();
		int rawPayloads = collectedRows.authorizationsOfRawPayloads(run).block().size();

		clock.setInstant(TestClock.START.plus(Duration.ofDays(1)));
		StepVerifier.create(purges.runIfDue()).expectNextCount(1).verifyComplete();

		assertThat(collected).hasSize(2);
		StepVerifier.create(collectedRows.labelledMetricSnapshotsOfPost(BUZZER_BEATER))
				.assertNext(rows -> assertThat(rows).isEqualTo(collected))
				.verifyComplete();
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(rawPayloads))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(4);
	}

	private long nbaHandle() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		platformApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", addBrand(admin, "NBA"))
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "instagram", "name", "@nba")).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		try {
			platformApi.takeRequest();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
		return ((Number) added.get("id")).longValue();
	}

	private long startRun(long handle, String status) {
		long run = manualRuns.run(admin, handle).id();
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].status").isEqualTo(status)
				.jsonPath("$[0].postsCollected").isEqualTo(4);
		return run;
	}

	private void queueTheOwnersHarvest() {
		platformApi.enqueueRecorded("instagram/owner-account.json");
		platformApi.enqueueRecorded("instagram/owner-media-page-1.json");
		platformApi.enqueueRecorded("instagram/owner-media-page-2.json");
		for (int post = 0; post < 4; post++) {
			platformApi.enqueueRecorded("instagram/media-insights.json");
		}
	}

	private String systemUserToken() {
		return instagramSettings.systemUserToken().reveal();
	}
}
