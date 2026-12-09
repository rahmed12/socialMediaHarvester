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

import com.harvester.socialmediaharvester.platform.facebook.FacebookSettings;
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
 * A Manual Run on an Authorized Facebook Handle, our own test Page connected by its owner: the Page is read with the
 * owner's Page token, each Post's lifetime Insights become Private Metric Snapshots, and the run is the
 * Authorization's health check. As for Instagram, the Authorization becomes Revoked 30 days after it Expired, and a
 * Revoked one deletes nothing.
 */
@AppTest
class AuthorizedFacebookRunTest {

	private static final String ARENA_POST = "109876543210987_122100000000000003";
	private static final String WARM_UP_REEL = "1234567890123401";
	private static final String OWNER_PAGE_TOKEN = "owner-page-token-for-facebook-run-test";
	private static final String SYSTEM_USERS_PAGE_TOKEN = "page-token-for-harvester-test-page";
	private static final int POSTS_IN_WINDOW = 5;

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
	FacebookSettings facebookSettings;

	private WebTestClient admin;

	@Test
	void privateMetricSnapshotsAreLifetimeInsightsLabelledPrivateAndPointAtTheAuthorization() {
		long handle = testPageHandle();
		long authorization = authorizationRows.authorize(handle, OWNER_PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();

		long run = startRun(handle, "COMPLETED");

		StepVerifier.create(collectedRows.reachSnapshotsOfPost(ARENA_POST))
				.assertNext(rows -> assertThat(rows).containsExactly(
						"run=" + run + " PRIVATE views=4210 reach=2875 likes=null authorization=" + authorization,
						"run=" + run + " PUBLIC views=null reach=null likes=57 authorization=" + authorization))
				.verifyComplete();
		StepVerifier.create(collectedRows.reachSnapshotsOfPost(WARM_UP_REEL))
				.assertNext(rows -> assertThat(rows).as("a Reel's Insights are its Page Post's")
						.containsExactly(
								"run=" + run + " PRIVATE views=4210 reach=2875 likes=null authorization="
										+ authorization,
								"run=" + run + " PUBLIC views=null reach=null likes=100 authorization="
										+ authorization))
				.verifyComplete();
	}

	@Test
	void everyCallIsMadeWithTheOwnersPageTokenAndEveryRawPayloadRecordsTheAuthorization()
			throws InterruptedException {
		long handle = testPageHandle();
		long authorization = authorizationRows.authorize(handle, OWNER_PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();

		long run = startRun(handle, "COMPLETED");

		for (int call = 0; call < 4 + POSTS_IN_WINDOW; call++) {
			RecordedRequest request = platformApi.takeRequest();
			assertThat(("Bearer " + OWNER_PAGE_TOKEN).equals(request.getHeaders().get("Authorization")))
					.as("call %d is made with the owner's Page token", call).isTrue();
		}
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(1 + 2 * POSTS_IN_WINDOW)
						.allSatisfy(payload -> assertThat(payload).endsWith(" authorization=" + authorization))
						.filteredOn(payload -> payload.startsWith("PRIVATE post.insights")).hasSize(POSTS_IN_WINDOW))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].lastVerifiedAt").isEqualTo("2026-01-01T00:00:00Z");
	}

	@Test
	void anOAuthException190ExpiresTheAuthorizationAndTheRunGoesOnWithTheSystemUser() throws InterruptedException {
		long handle = testPageHandle();
		authorizationRows.authorize(handle, OWNER_PAGE_TOKEN, null, null);
		platformApi.enqueueRecorded("facebook/error-invalid-access-token.json", 400, Map.of());
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		platformApi.enqueueRecorded("facebook/page.json");
		platformApi.enqueueRecorded("facebook/feed-page-1.json");
		platformApi.enqueueRecorded("facebook/feed-page-2.json");
		platformApi.enqueueRecorded("facebook/reels-page-1.json");

		long run = startRun(handle, "COMPLETED");

		platformApi.takeRequest();
		assertThat(("Bearer " + systemUserToken()).equals(platformApi.takeRequest().getHeaders().get("Authorization")))
				.as("our Pages are listed with the System User token").isTrue();
		for (int call = 0; call < 4; call++) {
			RecordedRequest request = platformApi.takeRequest();
			assertThat(("Bearer " + SYSTEM_USERS_PAGE_TOKEN).equals(request.getHeaders().get("Authorization")))
					.as("call %d is made with the Page token the System User holds", call).isTrue();
		}
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(1 + POSTS_IN_WINDOW)
						.allSatisfy(payload -> assertThat(payload).startsWith("PUBLIC").endsWith("authorization=null")))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("EXPIRED")
				.jsonPath("$[0].endedAt").isEqualTo("2026-01-01T00:00:00Z");
	}

	@Test
	void anExpiredFacebookAuthorizationBecomesRevokedAfterThirtyDaysWithoutAskingMeta() {
		long handle = testPageHandle();
		long authorization = authorizationRows.authorize(handle, OWNER_PAGE_TOKEN, null, null);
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
	void aRevokedFacebookAuthorizationDeletesNothingAtTheNextPurge() {
		long handle = testPageHandle();
		long authorization = authorizationRows.authorize(handle, OWNER_PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();
		long run = startRun(handle, "COMPLETED");
		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().is2xxSuccessful();
		// Setup: what was collected before the purge, to compare with after it.
		List<String> collected = collectedRows.reachSnapshotsOfPost(ARENA_POST).block();
		int rawPayloads = collectedRows.authorizationsOfRawPayloads(run).block().size();

		clock.setInstant(TestClock.START.plus(Duration.ofDays(1)));
		StepVerifier.create(purges.runIfDue()).expectNextCount(1).verifyComplete();

		assertThat(collected).hasSize(2);
		StepVerifier.create(collectedRows.reachSnapshotsOfPost(ARENA_POST))
				.assertNext(rows -> assertThat(rows).isEqualTo(collected))
				.verifyComplete();
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).hasSize(rawPayloads))
				.verifyComplete();
	}

	private long testPageHandle() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", addBrand(admin, "Harvester"))
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "facebook", "name", "@harvestertestpage")).exchange()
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
				.jsonPath("$[0].postsCollected").isEqualTo(POSTS_IN_WINDOW);
		return run;
	}

	private void queueTheOwnersHarvest() {
		platformApi.enqueueRecorded("facebook/page.json");
		platformApi.enqueueRecorded("facebook/feed-page-1.json");
		platformApi.enqueueRecorded("facebook/feed-page-2.json");
		platformApi.enqueueRecorded("facebook/reels-page-1.json");
		for (int post = 0; post < POSTS_IN_WINDOW; post++) {
			platformApi.enqueueRecorded("facebook/post-insights.json");
		}
	}

	private String systemUserToken() {
		return facebookSettings.systemUserToken().reveal();
	}
}
