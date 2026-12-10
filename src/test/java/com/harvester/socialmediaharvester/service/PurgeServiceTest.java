package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.DeletionReason;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.PostRows;
import com.harvester.socialmediaharvester.support.SchedulerWakeUps;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * The daily purge applies each Platform's retention rules (ADR 0002, 0006, 0009) as the Clock moves past them.
 * The recorded Harvest: one Handle, three Posts with one Metric Snapshot each, four Raw Payloads (its own too).
 */
@AppTest
class PurgeServiceTest {

	private static final String TOP_PLAYS = "Xq8VlTnD2aA";

	@Autowired
	PurgeService purges;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	CollectedRows collected;

	@Autowired
	AuthorizationRows authorizations;

	private final Set<Long> authorizedHandles = new HashSet<>();

	@Autowired
	PostRows postRows;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	SchedulerWakeUps scheduler;

	private WebTestClient admin;

	@BeforeEach
	void signInAsAdmin() {
		admin = signIn.asA(Role.ADMIN).mutateWith(csrf());
	}

	@Test
	void plainYouTubeHandlesKeepPostsSnapshotsAndRawPayloadsThirtyDaysAfterTheirLastFetch() {
		long handle = addYouTubeHandle("@NBA");
		long run = collect(handle);

		clock.advance(Duration.ofDays(29));
		purge();
		assertThat(postCount(handle)).isEqualTo(3);

		clock.advance(Duration.ofDays(2));
		purge();

		assertThat(postCount(handle)).isZero();
		StepVerifier.create(collected.rawPayloadsOfRun(run))
				.assertNext(rows -> assertThat(rows).isEmpty())
				.verifyComplete();
		// Newest first: this purge's entry, then the one from day 29, which deleted nothing.
		admin.get().uri("/api/deletion-log").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[?(@.reason == 'PLAIN_HANDLE_AGE')].posts").isEqualTo(List.of(3, 0))
				.jsonPath("$[?(@.reason == 'PLAIN_HANDLE_AGE')].metricSnapshots").isEqualTo(List.of(3, 0))
				.jsonPath("$[?(@.reason == 'PLAIN_HANDLE_AGE')].handleSnapshots").isEqualTo(List.of(1, 0))
				.jsonPath("$[?(@.reason == 'PLAIN_HANDLE_AGE')].rawPayloads").isEqualTo(List.of(4, 0))
				.jsonPath("$[?(@.reason == 'PLAIN_HANDLE_AGE')].scope")
						.isEqualTo(List.of("PLAIN_HANDLES", "PLAIN_HANDLES"));
	}

	@Test
	void anAuthorizedHandlesRawPayloadsGoThirtyDaysAfterTheirFetchWhileItsPostsAndSnapshotsStay() {
		long handle = authorizedYouTubeHandle("@NBA");
		long firstRun = collect(handle);
		clock.advance(Duration.ofDays(2));
		long secondRun = collect(handle);

		clock.advance(Duration.ofDays(30).plusHours(1));
		purge();

		StepVerifier.create(collected.rawPayloadsOfRun(firstRun))
				.assertNext(rows -> assertThat(rows).isEmpty())
				.verifyComplete();
		// Each Post's latest Public and latest Private Raw Payload, and the Handle's latest.
		StepVerifier.create(collected.rawPayloadsOfRun(secondRun))
				.assertNext(rows -> assertThat(rows).hasSize(7))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				// A Public and a Private Metric Snapshot per run.
				.jsonPath("$[*].metricSnapshots").isEqualTo(List.of(4, 4, 4));
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				// The first run's 7: 4 Public and 3 Private.
				.jsonPath("$[?(@.platform == 'youtube' && @.reason == 'RAW_PAYLOAD_AGE')].rawPayloads")
				.isEqualTo(List.of(7))
				.jsonPath("$[?(@.platform == 'youtube' && @.reason == 'RAW_PAYLOAD_AGE')].posts").isEqualTo(List.of(0))
				.jsonPath("$[?(@.reason == 'PLAIN_HANDLE_AGE')].rawPayloads").isEqualTo(List.of(0));
	}

	@Test
	void whatAHandleFetchedBeforeItsAuthorizationStillGoesThirtyDaysAfterItsFetch() {
		long handle = addYouTubeHandle("@NBA");
		collect(handle);
		clock.advance(Duration.ofDays(2));
		authorizations.authorize(handle, "owner-access-token", "owner-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));
		authorizedHandles.add(handle);
		collect(handle);

		clock.advance(Duration.ofDays(29).plusHours(1));
		purge();

		// The first run's Public Metric Snapshots are gone; the second run's Public and Private ones stay.
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[*].metricSnapshots").isEqualTo(List.of(2, 2, 2));
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath("$[?(@.reason == 'PLAIN_HANDLE_AGE')].metricSnapshots").isEqualTo(List.of(3));
	}

	@Test
	void anExpiredAuthorizationKeepsTheHandlesHistoryUntilItBecomesRevoked() {
		long handle = addYouTubeHandle("@NBA");
		long authorization = authorizations.authorize(handle, "owner-access-token", "owner-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));
		authorizedHandles.add(handle);
		collect(handle);
		authorizations.expire(authorization, TestClock.START.plus(Duration.ofDays(15)));

		clock.advance(Duration.ofDays(31));
		purge();

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[*].metricSnapshots").isEqualTo(List.of(2, 2, 2));
	}

	@Test
	void theNextPurgeAfterARevocationDeletesThePrivateDataFetchedUnderIt() {
		long handle = addYouTubeHandle("@NBA");
		long authorization = authorizations.authorize(handle, "owner-access-token", "owner-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));
		authorizedHandles.add(handle);
		long run = collect(handle);
		clock.advance(Duration.ofDays(5));
		disconnect(authorization);

		clock.advance(Duration.ofDays(1));
		purge();

		// The Public Metric Snapshots stay until the plain-Handle cap; the Private ones are gone.
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[*].metricSnapshots").isEqualTo(List.of(1, 1, 1));
		StepVerifier.create(collected.rawPayloadsOfRun(run))
				.assertNext(rows -> assertThat(rows).hasSize(4))
				.verifyComplete();
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath("$[?(@.reason == 'REVOKED_AUTHORIZATION')].scope")
				.isEqualTo(List.of("REVOKED_AUTHORIZATIONS"))
				.jsonPath("$[?(@.reason == 'REVOKED_AUTHORIZATION')].metricSnapshots").isEqualTo(List.of(3))
				.jsonPath("$[?(@.reason == 'REVOKED_AUTHORIZATION')].rawPayloads").isEqualTo(List.of(3))
				.jsonPath("$[?(@.reason == 'REVOKED_AUTHORIZATION')].posts").isEqualTo(List.of(0));
	}

	@Test
	void aReconnectedHandleStillLosesWhatItsRevokedAuthorizationFetchedBeforeThePlainHandleCap() {
		long handle = addYouTubeHandle("@NBA");
		long revoked = authorizations.authorize(handle, "owner-access-token", "owner-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));
		authorizedHandles.add(handle);
		collect(handle);
		clock.advance(Duration.ofDays(35));
		// The Posts are Frozen by now: a Tracking Window Override back to Dec 15 reaches them, as the recording does.
		enqueueHarvest(handle);
		ManualRuns.start(admin, Map.of("handleId", handle, "overrideDays", 52));
		scheduler.wakeUp();
		disconnect(revoked);
		authorizations.authorize(handle, "new-access-token", "new-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));

		clock.advance(Duration.ofHours(1));
		purge();

		// Only the Public Metric Snapshot of the second run is left: it is younger than the plain-Handle cap.
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[*].metricSnapshots").isEqualTo(List.of(1, 1, 1));
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath("$[?(@.reason == 'REVOKED_AUTHORIZATION')].metricSnapshots").isEqualTo(List.of(9));
	}

	@Test
	void theLatestRawPayloadOfEachPostAndHandleOutlivesTheRawPayloadAge() {
		long handle = authorizedYouTubeHandle("@NBA");
		long run = collect(handle);

		clock.advance(Duration.ofDays(60));
		purge();

		// The Handle's latest, and each Post's latest Public and latest Private one.
		StepVerifier.create(collected.rawPayloadsOfRun(run))
				.assertNext(rows -> assertThat(rows).hasSize(7))
				.verifyComplete();
		assertThat(postCount(handle)).isEqualTo(3);
	}

	@Test
	void normalizedDataGoesTwoYearsAfterCollectionEvenForAuthorizedHandles() {
		long handle = authorizedYouTubeHandle("@NBA");
		long run = collect(handle);

		clock.advance(Duration.ofDays(729));
		purge();
		assertThat(postCount(handle)).isEqualTo(3);

		clock.advance(Duration.ofDays(2));
		purge();

		assertThat(postCount(handle)).isZero();
		StepVerifier.create(collected.rawPayloadsOfRun(run))
				.assertNext(rows -> assertThat(rows).isEmpty())
				.verifyComplete();
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath("$[0].reason").isEqualTo("RAW_PAYLOAD_AGE")
				.jsonPath("$[1].reason").isEqualTo("NORMALIZED_DATA_AGE")
				.jsonPath("$[1].scope").isEqualTo("PLATFORM")
				.jsonPath("$[1].posts").isEqualTo(3)
				.jsonPath("$[1].metricSnapshots").isEqualTo(6)
				.jsonPath("$[1].handleSnapshots").isEqualTo(1)
				.jsonPath("$[1].rawPayloads").isEqualTo(7);
	}

	@Test
	void anAuthorizedHandlesMetricSnapshotsGoTwoYearsAfterTheyWereObservedWhileItsPostsAreStillFetched() {
		long handle = authorizedYouTubeHandle("@NBA");
		collect(handle);
		clock.advance(Duration.ofDays(731));
		// A Tracking Window Override back to the Posts' publication reaches them again, so they stay.
		enqueueHarvest(handle);
		ManualRuns.start(admin, Map.of("handleId", handle, "overrideDays", 750));
		scheduler.wakeUp();

		clock.advance(Duration.ofHours(1));
		purge();

		// The first run's Public and Private Metric Snapshots are gone; the second run's stay.
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[*].metricSnapshots").isEqualTo(List.of(2, 2, 2));
		String youTubeNormalizedDataAge = "$[?(@.platform == 'youtube' && @.reason == '%s')]"
				.formatted(DeletionReason.NORMALIZED_DATA_AGE);
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath(youTubeNormalizedDataAge + ".metricSnapshots").isEqualTo(List.of(6))
				.jsonPath(youTubeNormalizedDataAge + ".posts").isEqualTo(List.of(0));
	}

	@Test
	void unavailableYouTubePostsGoInTheNextPurge() {
		long handle = addYouTubeHandle("@NBA");
		collect(handle);
		postRows.markUnavailable(TOP_PLAYS, TestClock.START).block();

		clock.advance(Duration.ofHours(4));
		purge();

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[?(@.platformPostId == '%s')]".formatted(TOP_PLAYS)).isEmpty();
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath("$[?(@.reason == 'UNAVAILABLE_POSTS')].posts").isEqualTo(List.of(1))
				.jsonPath("$[?(@.reason == 'UNAVAILABLE_POSTS')].metricSnapshots").isEqualTo(List.of(1))
				.jsonPath("$[?(@.reason == 'UNAVAILABLE_POSTS')].rawPayloads").isEqualTo(List.of(1));
	}

	@Test
	void theDeletionLogHoldsCountsAndTimesButNeverTheDeletedContent() {
		long handle = addYouTubeHandle("@NBA");
		collect(handle);
		clock.advance(Duration.ofDays(31));

		purge();

		String log = admin.get().uri("/api/deletion-log").exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
		assertThat(log).contains("\"requestedAt\":\"2026-02-01T00:00:00Z\"", "\"platformName\":\"YouTube\"")
				.doesNotContain(TOP_PLAYS, "@NBA", "title");
	}

	/**
	 * A YouTube Handle with an Active Authorization whose access token outlasts every test, so its runs read Private
	 * Data too and never refresh the token.
	 */
	private long authorizedYouTubeHandle(String name) {
		long handle = addYouTubeHandle(name);
		authorizations.authorize(handle, "owner-access-token", "owner-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));
		authorizedHandles.add(handle);
		return handle;
	}

	/** An Admin disconnects the Authorization, which makes it Revoked; Google answers the token's revocation. */
	private void disconnect(long authorization) {
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");
		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().is2xxSuccessful();
	}

	/** One check of the purge timer at the Clock's time. */
	private void purge() {
		StepVerifier.create(purges.runIfDue()).thenConsumeWhile(ran -> true).verifyComplete();
	}

	private int postCount(long handle) {
		return admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectStatus().isOk()
				.expectBodyList(Object.class).returnResult().getResponseBody().size();
	}

	private long addYouTubeHandle(String name) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		Map<?, ?> brand = admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "Brand of " + name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", brand.get("id"))
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}

	/** A Manual Run on the recorded Harvest; returns the run's id. */
	private long collect(long handle) {
		enqueueHarvest(handle);
		return manualRuns.run(admin, handle).id();
	}

	private void enqueueHarvest(long handle) {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
		if (authorizedHandles.contains(handle)) {
			platformApi.enqueueRecorded("youtube/analytics-video-report.json");
		}
	}
}
