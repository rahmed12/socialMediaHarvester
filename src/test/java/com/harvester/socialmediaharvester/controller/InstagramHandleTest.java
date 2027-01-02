package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.platform.instagram.InstagramSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.MetaRateLimitRefusals;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SchedulerWakeUps;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * Instagram Handles through Business Discovery, end to end: adding one, a Manual Run normalizing its Posts, Meta's
 * reported Rate Limit pausing runs, and the failures that stop a Handle or count as a Platform outage.
 */
@AppTest
@ExtendWith(OutputCaptureExtension.class)
class InstagramHandleTest {

	private static final String USAGE = "X-App-Usage";

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	SchedulerWakeUps scheduler;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	InstagramSettings instagramSettings;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Test
	void anAdminAddsAnInstagramHandleFoundThroughBusinessDiscovery() {
		WebTestClient admin = admin();
		platformApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");

		addHandle(admin, addBrand(admin, "NBA"), "@nba").expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.platform").isEqualTo("instagram")
				.jsonPath("$.platformName").isEqualTo("Instagram")
				.jsonPath("$.name").isEqualTo("@nba");
	}

	@Test
	void anUnknownUsernameIsRefusedWhenAdding() {
		WebTestClient admin = admin();
		platformApi.enqueueRecorded("instagram/error-unknown-username.json", 400, Map.of());

		addHandle(admin, addBrand(admin, "Nobody"), "no.such.account.anywhere").expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("Instagram has no Handle with this name");
	}

	@Test
	void aRefusedSystemCredentialWhenAddingIsAnOutageNotAnUnknownHandle(CapturedOutput output) {
		WebTestClient admin = admin();
		platformApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());

		addHandle(admin, addBrand(admin, "NBA"), "@nba").expectStatus().isEqualTo(502)
				.expectBody().jsonPath("$.detail")
				.isEqualTo("Instagram's System Credential failed; "
						+ "an Admin must fix it before anything can be read there");

		assertThat(output.getAll().contains(systemUserToken())).as("the token is logged").isFalse();
	}

	@Test
	void aManualRunNormalizesEveryPostInTheWindowWithItsTypeAndHiddenCountsAsNotGiven() {
		WebTestClient admin = admin();
		long handle = nbaHandle(admin);
		queueTheNbaPages(Map.of());

		manualRuns.run(admin, handle);

		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].status").isEqualTo("COMPLETED")
				.jsonPath("$[0].postsCollected").isEqualTo(4)
				.jsonPath("$[0].followers").isEqualTo(91834512);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(4)
				.jsonPath("$[0].platformPostId").isEqualTo("18047712345678901")
				.jsonPath("$[0].postType").isEqualTo("REEL")
				.jsonPath("$[0].nativeType").isEqualTo("VIDEO/REELS")
				.jsonPath("$[0].publishedAt").isEqualTo("2025-12-31T22:15:00Z")
				.jsonPath("$[0].permalink").isEqualTo("https://www.instagram.com/reel/DSa1bC2dE3f/")
				.jsonPath("$[0].text").isEqualTo("Buzzer-beater to close out 2025")
				.jsonPath("$[0].latestMetrics.views").isEqualTo(2310544)
				.jsonPath("$[0].latestMetrics.likes").isEqualTo(184220)
				.jsonPath("$[0].latestMetrics.comments").isEqualTo(1532)
				.jsonPath("$[1].postType").isEqualTo("CAROUSEL")
				.jsonPath("$[1].nativeType").isEqualTo("CAROUSEL_ALBUM/FEED")
				.jsonPath("$[1].latestMetrics.views").doesNotExist()
				.jsonPath("$[2].postType").isEqualTo("REEL")
				.jsonPath("$[2].latestMetrics.views").doesNotExist()
				.jsonPath("$[2].latestMetrics.likes").isEqualTo(120456)
				.jsonPath("$[3].postType").isEqualTo("IMAGE")
				.jsonPath("$[3].nativeType").isEqualTo("IMAGE/FEED");
	}

	@Test
	void anUnknownUsernameDuringARunMakesTheHandleStopped() {
		WebTestClient admin = admin();
		long handle = nbaHandle(admin);
		platformApi.enqueueRecorded("instagram/error-unknown-username.json", 400, Map.of());

		assertThat(manualRuns.run(admin, handle).status()).isEqualTo(CollectionRunStatus.FAILED);

		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.status").isEqualTo("STOPPED");
	}

	@Test
	void aRefusedSystemCredentialDuringARunFailsTheRunAndLeavesTheHandleActive(CapturedOutput output) {
		WebTestClient admin = admin();
		long handle = nbaHandle(admin);
		platformApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());

		assertThat(manualRuns.run(admin, handle).status()).isEqualTo(CollectionRunStatus.FAILED);

		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.status").isEqualTo("ACTIVE");
		assertThat(output.getAll().contains("Instagram's System Credential failed")).as("the failure is logged")
				.isTrue();
		assertThat(output.getAll().contains(systemUserToken())).as("the token is logged").isFalse();
	}

	@Test
	void aManualRunGoesOnBelowTheManualThresholdAndStopsPartialOnceMetaReportsIt() {
		WebTestClient admin = admin();
		long handle = nbaHandle(admin);
		int manualThreshold = instagramSettings.rateLimit().manualPausePercent();
		queueTheNbaPages(Map.of(USAGE, usage(manualThreshold - 1)));

		assertThat(manualRuns.run(admin, handle).status()).isEqualTo(CollectionRunStatus.COMPLETED);

		platformApi.enqueueRecorded("instagram/business-discovery-page-1.json", 200,
				Map.of(USAGE, usage(manualThreshold)));
		int requestsBefore = platformApi.requestsReceived();

		CollectionRun stopped = manualRuns.run(admin, handle);

		assertThat(stopped.status()).isEqualTo(CollectionRunStatus.PARTIAL);
		assertThat(stopped.postsCollected()).isEqualTo(3);
		assertThat(platformApi.requestsReceived() - requestsBefore).isEqualTo(1);
	}

	@Test
	void metasRateLimitRefusalPausesThePlatformForTheSetTime() {
		WebTestClient admin = admin();
		long handle = nbaHandle(admin);
		platformApi.enqueueRecorded("instagram/error-application-request-limit.json", 403, Map.of(USAGE,
				"{\"call_count\":11,\"total_time\":103,\"total_cputime\":40}"));

		assertThat(manualRuns.run(admin, handle).status()).isEqualTo(CollectionRunStatus.PARTIAL);

		Duration pause = instagramSettings.rateLimit().pauseWhenReached();
		clock.setInstant(clock.instant().plus(pause).minusSeconds(1));
		int requestsBefore = platformApi.requestsReceived();
		ManualRuns.start(admin, Map.of("handleId", handle));
		assertThat(scheduler.wakeUp()).as("Manual Runs wait while paused").isEmpty();
		assertThat(platformApi.requestsReceived()).as("no call while paused").isEqualTo(requestsBefore);

		clock.setInstant(clock.instant().plusSeconds(1));
		queueTheNbaPages(Map.of());
		assertThat(scheduler.wakeUp()).singleElement()
				.satisfies(run -> assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED));
	}

	@Test
	void aLookupMetaRefusesForItsAppRateLimitSaysTheRateLimitIsUsedUpAndPausesRuns() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		MetaRateLimitRefusals.enqueue(platformApi, MetaRateLimitRefusals.APPLICATION_REQUEST_LIMIT);

		addHandle(admin, brand, "@nba").expectStatus().isEqualTo(503)
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Instagram's Rate Limit is used up; try again after it resets");

		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn("instagram"), CollectionRunKind.MANUAL))
				.as("Instagram's Collection Runs pause").expectNext(false).verifyComplete();
	}

	@ParameterizedTest(name = "code {0}")
	@ValueSource(ints = { MetaRateLimitRefusals.USER_REQUEST_LIMIT,
		MetaRateLimitRefusals.INSTAGRAM_BUSINESS_USE_CASE_LIMIT })
	void aLookupMetaRefusesForAnotherRateLimitSaysTheRateLimitIsUsedUpWithoutPausingRuns(int code) {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		MetaRateLimitRefusals.enqueue(platformApi, code);

		addHandle(admin, brand, "@nba").expectStatus().isEqualTo(503)
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Instagram's Rate Limit is used up; try again after it resets");

		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn("instagram"), CollectionRunKind.MANUAL))
				.as("Instagram's Collection Runs go on").expectNext(true).verifyComplete();
	}

	private long nbaHandle(WebTestClient admin) {
		platformApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");
		Map<?, ?> handle = addHandle(admin, addBrand(admin, "NBA"), "@nba").expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}

	private static WebTestClient.ResponseSpec addHandle(WebTestClient admin, long brand, String name) {
		return admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "instagram", "name", name)).exchange();
	}

	private void queueTheNbaPages(Map<String, String> headers) {
		platformApi.enqueueRecorded("instagram/business-discovery-page-1.json", 200, headers);
		platformApi.enqueueRecorded("instagram/business-discovery-page-2.json", 200, headers);
	}

	/** Meta's header with {@code total_time} at this share, the other shares lower. */
	private static String usage(int totalTimePercent) {
		return "{\"call_count\":5,\"total_time\":" + totalTimePercent + ",\"total_cputime\":7}";
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}

	private String systemUserToken() {
		return instagramSettings.systemUserToken().reveal();
	}
}
