package com.harvester.socialmediaharvester.service;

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
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.HandleRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SchedulerTicks;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * The scheduler queues each Handle's regular runs at its Collection Schedule's UTC times, runs them within the
 * Platform's Rate Limit, and skips times missed while the app was down. The test profile's YouTube default
 * schedule is every day at 09:00 UTC; the clock starts at 2026-01-01T00:00Z.
 */
@AppTest
class CollectionSchedulerTest {

	private static final Instant NINE = Instant.parse("2026-01-01T09:00:00Z");
	/** 09:00 UTC is in YouTube's day of 2026-01-01 (Pacific); the next one starts at 08:00 UTC. */
	private static final Instant NEXT_PACIFIC_DAY = Instant.parse("2026-01-02T08:00:00Z");

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	SchedulerTicks scheduler;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Autowired
	HandleRows handleRows;

	@Test
	void aNewHandleGetsItsPlatformsDefaultScheduleAndItsFirstRegularRunAtThatTime() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("09:00"))
				.jsonPath("$.dayRule").isEqualTo("EVERY_DAY")
				.jsonPath("$.trackingWindowDays").isEqualTo(youTubeSettings.defaultTrackingWindowDays())
				.jsonPath("$.nextRunAt").isEqualTo("2026-01-01T09:00:00Z");
		clock.setInstant(NINE.minusSeconds(1));
		assertThat(scheduler.tick()).isEmpty();

		clock.setInstant(NINE);
		queueTheNbaHarvest();
		List<CollectionRun> ran = scheduler.tick();

		assertThat(ran).singleElement().satisfies(run -> {
			assertThat(run.kind()).isEqualTo(CollectionRunKind.SCHEDULED);
			assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED);
		});
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("SCHEDULED")
				.jsonPath("$[0].status").isEqualTo("COMPLETED")
				.jsonPath("$[0].dueAt").isEqualTo("2026-01-01T09:00:00Z")
				.jsonPath("$[0].postsCollected").isEqualTo(3);
	}

	@Test
	void aLateStartDoesNotShiftTheNextRunTime() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		clock.setInstant(Instant.parse("2026-01-01T09:04:00Z"));
		queueTheNbaHarvest();

		assertThat(scheduler.tick()).hasSize(1);

		admin.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectBody().jsonPath("$.nextRunAt").isEqualTo("2026-01-02T09:00:00Z");
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].dueAt").isEqualTo("2026-01-01T09:00:00Z")
				.jsonPath("$[0].startedAt").isEqualTo("2026-01-01T09:04:00Z");
	}

	@Test
	void aRunTimeMissedWhileTheAppWasDownIsSkippedNotReplayed() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		int requestsBefore = platformApi.requestsReceived();
		clock.setInstant(Instant.parse("2026-01-01T13:00:00Z"));

		assertThat(scheduler.tick()).isEmpty();

		assertThat(platformApi.requestsReceived()).as("no call to YouTube").isEqualTo(requestsBefore);
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(0);
		admin.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectBody().jsonPath("$.nextRunAt").isEqualTo("2026-01-02T09:00:00Z");
	}

	@Test
	void aDueRunWaitsForTheRateLimitAndKeepsOneWaitingRunPerHandle() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		saveSchedule(admin, handle, Map.of("times", List.of("09:00", "10:00"), "dayRule", "EVERY_DAY"));
		clock.setInstant(NINE);
		useUpWhatScheduledRunsMayUse();
		assertThat(scheduler.tick()).isEmpty();
		clock.setInstant(Instant.parse("2026-01-01T10:00:00Z"));
		assertThat(scheduler.tick()).isEmpty();
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].status").isEqualTo("QUEUED")
				.jsonPath("$[0].dueAt").isEqualTo("2026-01-01T09:00:00Z")
				.jsonPath("$[0].startedAt").value(nullValue());

		clock.setInstant(NEXT_PACIFIC_DAY);
		queueTheNbaHarvest();

		assertThat(scheduler.tick()).singleElement()
				.satisfies(run -> assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED));
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].dueAt").isEqualTo("2026-01-01T09:00:00Z")
				.jsonPath("$[0].startedAt").isEqualTo("2026-01-02T08:00:00Z");
	}

	@Test
	void aScheduledRunThatEndsPartialGetsAFreshRunOnceTheRateLimitAllows() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		clock.setInstant(NINE);
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.SCHEDULED)
				.charge(scheduledLimit() - 2).block();
		queueTheNbaHarvest();
		assertThat(scheduler.tick()).singleElement()
				.satisfies(run -> assertThat(run.status()).isEqualTo(CollectionRunStatus.PARTIAL));
		platformApi.reset();
		clock.setInstant(NEXT_PACIFIC_DAY.minusSeconds(1));
		assertThat(scheduler.tick()).isEmpty();

		clock.setInstant(NEXT_PACIFIC_DAY);
		queueTheNbaHarvest();

		assertThat(scheduler.tick()).singleElement()
				.satisfies(run -> assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED));
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].status").isEqualTo("COMPLETED")
				.jsonPath("$[0].dueAt").isEqualTo("2026-01-02T08:00:00Z")
				.jsonPath("$[0].postsCollected").isEqualTo(3)
				.jsonPath("$[1].status").isEqualTo("PARTIAL");
	}

	@Test
	void aStoppedHandleGetsNoScheduledRuns() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		handleRows.markStopped(handle).block();
		clock.setInstant(NINE);

		assertThat(scheduler.tick()).isEmpty();

		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(0);
		admin.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("09:00"))
				.jsonPath("$.nextRunAt").value(nullValue());
	}

	@Test
	void aManualRunIsRefusedWhileTheHandleHasARunRunning() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);
		handleRows.markRunning(handle, NINE).block();

		admin.post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isEqualTo(409)
				.expectBody().jsonPath("$.detail").isEqualTo("A Collection Run is already running on this Handle");
	}

	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}

	/** Adds @NBA, the Handle the recordings are of, to a new Brand. */
	private long nbaHandle(WebTestClient admin) {
		long brand = idOf(admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "NBA")).exchange());
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		return idOf(admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange());
	}

	private static long idOf(WebTestClient.ResponseSpec created) {
		Map<?, ?> body = created.expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) body.get("id")).longValue();
	}

	static void saveSchedule(WebTestClient admin, long handle, Map<String, ?> schedule) {
		admin.put().uri("/api/handles/{id}/schedule", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(schedule).exchange()
				.expectStatus().isOk();
	}

	private void useUpWhatScheduledRunsMayUse() {
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.SCHEDULED)
				.charge(scheduledLimit()).block();
	}

	private int scheduledLimit() {
		int cap = youTubeSettings.rateLimit().dailyCap();
		return cap - cap * youTubeSettings.rateLimit().reservePercent() / 100;
	}

	private void queueTheNbaHarvest() {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
	}
}
