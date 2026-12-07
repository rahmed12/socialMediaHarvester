package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.HandleRows;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.ManualRuns.QueuedRun;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SchedulerWakeUps;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * Manual Runs at every scope, with an optional Tracking Window Override: each Handle in scope gets its own run,
 * queued ahead of scheduled runs, and the Collection Runs screen shows the queue and recent runs. The test profile's
 * YouTube default Tracking Window is 14 days, its schedule every day at 09:00 UTC; the clock starts at
 * 2026-01-01T00:00Z, which is still 2025-12-31 in YouTube's Pacific day.
 */
@AppTest
class ManualRunControllerTest {

	/** When YouTube's next Pacific day starts after the clock's start. */
	private static final Instant NEXT_PACIFIC_DAY = Instant.parse("2026-01-01T08:00:00Z");

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	SchedulerWakeUps scheduler;

	@Autowired
	TestClock clock;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Autowired
	HandleRows handleRows;

	@Test
	void aManualRunOnOneHandleIsQueuedAndRunsOnTheNextWakeUp() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		int requestsBefore = platformApi.requestsReceived();

		List<QueuedRun> queued = ManualRuns.start(signedInAs(Role.OPERATOR), Map.of("handleId", handle));

		assertThat(queued).singleElement().satisfies(run -> {
			assertThat(run.handleId()).isEqualTo(handle);
			assertThat(run.status()).isEqualTo("QUEUED");
			assertThat(run.trackingWindowDays()).isEqualTo(youTubeSettings.defaultTrackingWindowDays());
			assertThat(run.overrideDays()).isNull();
		});
		assertThat(platformApi.requestsReceived()).as("nothing called before a Wake-up").isEqualTo(requestsBefore);
		queueTheNbaHarvest();
		assertThat(scheduler.wakeUp()).singleElement().satisfies(run -> {
			assertThat(run.kind()).isEqualTo(CollectionRunKind.MANUAL);
			assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED);
		});
	}

	@Test
	void anOverrideWidensOnlyThatRunAndLeavesTheHandlesTrackingWindowAndScheduleAlone() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		List<QueuedRun> queued = ManualRuns.start(admin, Map.of("handleId", handle, "overrideDays", 100));

		assertThat(queued).singleElement().satisfies(run -> {
			assertThat(run.trackingWindowDays()).isEqualTo(100);
			assertThat(run.overrideDays()).isEqualTo(100);
		});
		assertThat(scheduler.wakeUp()).singleElement()
				.satisfies(run -> assertThat(run.trackingWindowDays()).isEqualTo(100));
		admin.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectBody()
				.jsonPath("$.trackingWindowDays").isEqualTo(youTubeSettings.defaultTrackingWindowDays())
				.jsonPath("$.times").isEqualTo(List.of("09:00"))
				.jsonPath("$.nextRunAt").isEqualTo("2026-01-01T09:00:00Z");
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].trackingWindowDays").isEqualTo(100)
				.jsonPath("$[0].overrideDays").isEqualTo(100);
	}

	@Test
	void eachActiveHandleInAScopeGetsItsOwnRun() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long nbaBrand = addBrand(admin, "NBA");
		long nba = addYouTubeHandle(admin, nbaBrand, "@NBA", "WJ2lWNubArHWmf3FIHbfcQ");
		long nbaTv = addYouTubeHandle(admin, nbaBrand, "@NBATV", "TVnbaTVnbaTVnbaTVnbaTV");
		long wnba = addYouTubeHandle(admin, addBrand(admin, "WNBA"), "@WNBA", "WNBAwnbaWNBAwnbaWNBAwn");
		handleRows.markStopped(nbaTv).block();
		WebTestClient operator = signedInAs(Role.OPERATOR);

		assertThat(handlesOf(ManualRuns.start(operator, Map.of("brandId", nbaBrand, "platform", "youtube"))))
				.containsExactly(nba);
		assertThat(handlesOf(ManualRuns.start(operator, Map.of("brandId", nbaBrand)))).containsExactly(nba);
		assertThat(handlesOf(ManualRuns.start(operator, Map.of("platform", "youtube"))))
				.containsExactlyInAnyOrder(nba, wnba);
		operator.get().uri("/api/collection-runs").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.queued.length()").isEqualTo(2)
				.jsonPath("$.queued[0].kind").isEqualTo("MANUAL")
				.jsonPath("$.recent.length()").isEqualTo(0);
	}

	@Test
	void aHandleWithAManualRunWaitingKeepsThatOne() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		QueuedRun first = ManualRuns.start(admin, Map.of("handleId", handle, "overrideDays", 30)).getFirst();

		QueuedRun again = ManualRuns.start(admin, Map.of("handleId", handle)).getFirst();

		assertThat(again.id()).isEqualTo(first.id());
		assertThat(again.overrideDays()).isEqualTo(30);
	}

	@Test
	void manualRunsGoAheadOfScheduledRunsAndMayUseTheReserve() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		clock.setInstant(Instant.parse("2026-01-01T09:00:00Z"));
		int cap = youTubeSettings.rateLimit().dailyCap();
		int reserve = cap * youTubeSettings.rateLimit().reservePercent() / 100;
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.SCHEDULED).charge(cap - reserve)
				.block();
		ManualRuns.start(admin, Map.of("handleId", handle));
		queueTheNbaHarvest();

		List<CollectionRun> ran = scheduler.wakeUp();

		assertThat(ran).singleElement().satisfies(run -> {
			assertThat(run.kind()).isEqualTo(CollectionRunKind.MANUAL);
			assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED);
		});
		admin.get().uri("/api/collection-runs").exchange()
				.expectBody()
				.jsonPath("$.queued.length()").isEqualTo(1)
				.jsonPath("$.queued[0].kind").isEqualTo("SCHEDULED")
				.jsonPath("$.recent.length()").isEqualTo(1)
				.jsonPath("$.recent[0].kind").isEqualTo("MANUAL")
				.jsonPath("$.recent[0].status").isEqualTo("COMPLETED")
				.jsonPath("$.recent[0].handleName").isEqualTo("@NBA")
				.jsonPath("$.recent[0].brandName").isEqualTo("NBA")
				.jsonPath("$.recent[0].platformName").isEqualTo("YouTube");
	}

	@Test
	void aManualRunThatEndsPartialIsRequeuedWithTheSameOverride() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.MANUAL)
				.charge(youTubeSettings.rateLimit().dailyCap() - 2).block();
		ManualRuns.start(admin, Map.of("handleId", handle, "overrideDays", 20));
		queueTheNbaHarvest();
		assertThat(scheduler.wakeUp()).singleElement()
				.satisfies(run -> assertThat(run.status()).isEqualTo(CollectionRunStatus.PARTIAL));
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].status").isEqualTo("QUEUED")
				.jsonPath("$[0].kind").isEqualTo("MANUAL")
				.jsonPath("$[0].overrideDays").isEqualTo(20)
				.jsonPath("$[0].dueAt").isEqualTo("2026-01-01T08:00:00Z");
		platformApi.reset();
		clock.setInstant(NEXT_PACIFIC_DAY.minusSeconds(1));
		assertThat(scheduler.wakeUp()).isEmpty();

		clock.setInstant(NEXT_PACIFIC_DAY);
		queueTheNbaHarvest();

		assertThat(scheduler.wakeUp()).singleElement().satisfies(run -> {
			assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED);
			assertThat(run.kind()).isEqualTo(CollectionRunKind.MANUAL);
			assertThat(run.trackingWindowDays()).isEqualTo(20);
			assertThat(run.overrideDays()).isEqualTo(20);
		});
	}

	@Test
	void theEstimateShowsTheExpectedCostAndTheReserveLeft() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long nbaBrand = addBrand(admin, "NBA");
		long nba = addYouTubeHandle(admin, nbaBrand, "@NBA", "WJ2lWNubArHWmf3FIHbfcQ");
		WebTestClient operator = signedInAs(Role.OPERATOR);
		operator.get().uri("/api/manual-runs/estimate?handleId={id}", nba).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].platform").isEqualTo("youtube")
				.jsonPath("$[0].platformName").isEqualTo("YouTube")
				.jsonPath("$[0].handles").isEqualTo(1)
				.jsonPath("$[0].expectedCost").isEqualTo(0)
				.jsonPath("$[0].handlesWithoutEstimate").isEqualTo(1)
				.jsonPath("$[0].remainingReserve").isEqualTo(1000)
				// Adding @NBA looked its name up for one unit.
				.jsonPath("$[0].remainingForManualRuns").isEqualTo(9999);
		queueTheNbaHarvest();
		ManualRuns.start(operator, Map.of("handleId", nba));
		assertThat(scheduler.wakeUp()).singleElement().satisfies(run -> assertThat(run.cost()).isEqualTo(4));
		addYouTubeHandle(admin, nbaBrand, "@NBATV", "TVnbaTVnbaTVnbaTVnbaTV");

		// @NBA's last run cost 4 over 14 days; @NBATV has no run, so the Platform's average stands in for it.
		operator.get().uri("/api/manual-runs/estimate?brandId={id}&overrideDays=28", nbaBrand).exchange()
				.expectBody()
				.jsonPath("$[0].handles").isEqualTo(2)
				.jsonPath("$[0].expectedCost").isEqualTo(16)
				.jsonPath("$[0].handlesWithoutEstimate").isEqualTo(0)
				.jsonPath("$[0].remainingReserve").isEqualTo(1000)
				// Two lookups of a unit each, and @NBA's run of four.
				.jsonPath("$[0].remainingForManualRuns").isEqualTo(9994);
	}

	@Test
	void aRequestWithoutOneScopeIsRefused() {
		WebTestClient operator = signedInAs(Role.OPERATOR);

		operator.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("handleId", 1, "platform", "youtube")).exchange()
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo(
						"A Manual Run covers one Handle, one Brand (on one Platform or all of them) "
								+ "or one whole Platform");
		operator.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of()).exchange()
				.expectStatus().isBadRequest();
		operator.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "overrideDays", 0)).exchange()
				.expectStatus().isBadRequest();
	}

	@Test
	void aScopeThatDoesNotExistIsNotFound() {
		WebTestClient operator = signedInAs(Role.OPERATOR);

		operator.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("handleId", 999)).exchange()
				.expectStatus().isNotFound();
		operator.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("brandId", 999)).exchange()
				.expectStatus().isNotFound();
		operator.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "myspace")).exchange()
				.expectStatus().isBadRequest();
	}

	@Test
	void aStoppedHandleTakesNoManualRun() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		handleRows.markStopped(handle).block();

		admin.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("handleId", handle)).exchange()
				.expectStatus().isEqualTo(409)
				.expectBody().jsonPath("$.detail").isEqualTo("This Handle is stopped; restart it first");
	}

	@Test
	void viewersMayNotStartManualRunsNorSeeTheQueue() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		WebTestClient viewer = signedInAs(Role.VIEWER);

		viewer.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("handleId", handle)).exchange()
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
		viewer.get().uri("/api/manual-runs/estimate?handleId={id}", handle).exchange()
				.expectStatus().isForbidden();
		viewer.get().uri("/api/collection-runs").exchange()
				.expectStatus().isForbidden();
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void aManualRunOnAHandleWithARunRunningWaitsForItToEnd() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		handleRows.markRunning(handle, clock.instant()).block();

		ManualRuns.start(admin, Map.of("handleId", handle));

		assertThat(scheduler.wakeUp()).isEmpty();
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].status").isEqualTo("QUEUED")
				.jsonPath("$[0].startedAt").value(nullValue());
	}

	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}

	private long nbaHandle(WebTestClient admin) {
		return addYouTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "WJ2lWNubArHWmf3FIHbfcQ");
	}

	/** Adds a YouTube Handle whose channel id is {@code channelIdTail} after the recording's "UC". */
	private long addYouTubeHandle(WebTestClient admin, long brand, String name, String channelIdTail) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json",
				recording -> recording.replace("WJ2lWNubArHWmf3FIHbfcQ", channelIdTail));
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", brand)
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) added.get("id")).longValue();
	}

	private static List<Long> handlesOf(List<QueuedRun> runs) {
		return runs.stream().map(QueuedRun::handleId).toList();
	}

	private void queueTheNbaHarvest() {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
	}
}
