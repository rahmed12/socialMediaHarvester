package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.HandleRows;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SchedulerWakeUps;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Frozen Posts of Authorized YouTube Handles get a monthly Retention Refresh (ADR 0009): the scheduler re-fetches
 * them once their last fetch is 25 days old, after the Collection Runs due on the Platform. The recorded Harvest
 * gives the Handle three Posts published in late December 2025, all Frozen 14 days after the first run.
 */
@AppTest
class RetentionRefreshTest {

	private static final String OLDEST_VIDEO = "Rt5nYb0kJeU";

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	AuthorizationRows authorizations;

	@Autowired
	HandleRows handleRows;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	SchedulerWakeUps scheduler;

	@Autowired
	PurgeService purges;

	private WebTestClient admin;

	@BeforeEach
	void signInAsAdmin() {
		admin = signIn.asA(Role.ADMIN).mutateWith(csrf());
	}

	@Test
	void frozenPostsOfAnAuthorizedYouTubeHandleAreRefreshedOnceTheirLastFetchIsTwentyFiveDaysOld() {
		long handle = authorizedYouTubeHandle("@NBA");
		collect(handle, true);

		clock.advance(Duration.ofDays(24));
		assertThat(scheduler.wakeUp()).isEmpty();

		clock.advance(Duration.ofDays(2));
		enqueueRefresh(VideosAnswer.NONE);
		List<CollectionRun> ran = scheduler.wakeUp();

		assertThat(ran).singleElement().satisfies(refresh -> {
			assertThat(refresh.kind()).isEqualTo(CollectionRunKind.RETENTION_REFRESH);
			assertThat(refresh.status()).isEqualTo(CollectionRunStatus.COMPLETED);
			assertThat(refresh.postsCollected()).isEqualTo(3);
			// channels.list, one playlistItems.list page and one videos.list; the Analytics report is charged to
			// its own bucket, not the run's cost.
			assertThat(refresh.cost()).isEqualTo(3);
		});
		// One more Public and one more Private Metric Snapshot per Post.
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[*].metricSnapshots").isEqualTo(List.of(4, 4, 4));
		// Refreshed, the Posts are not due again the next day.
		clock.advance(Duration.ofDays(1));
		assertThat(scheduler.wakeUp()).isEmpty();
	}

	@Test
	void aVideoYouTubeNoLongerHasBecomesUnavailableAtItsRetentionRefreshAndGoesInTheNextPurge() {
		long handle = authorizedYouTubeHandle("@NBA");
		collect(handle, true);
		clock.advance(Duration.ofDays(26));
		enqueueRefresh(VideosAnswer.WITHOUT_OLDEST_VIDEO);
		scheduler.wakeUp();

		StepVerifier.create(purges.runIfDue()).thenConsumeWhile(ran -> true).verifyComplete();

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[?(@.platformPostId == '%s')]".formatted(OLDEST_VIDEO)).isEmpty();
	}

	@Test
	void aStoppedHandleWhoseAuthorizationIsActiveStillHasItsFrozenPostsRefreshed() {
		long handle = authorizedYouTubeHandle("@NBA");
		collect(handle, true);
		handleRows.markStopped(handle).block();

		clock.advance(Duration.ofDays(26));
		enqueueRefresh(VideosAnswer.NONE);
		List<CollectionRun> ran = scheduler.wakeUp();

		assertThat(ran).singleElement().satisfies(refresh -> {
			assertThat(refresh.kind()).isEqualTo(CollectionRunKind.RETENTION_REFRESH);
			assertThat(refresh.status()).isEqualTo(CollectionRunStatus.COMPLETED);
			assertThat(refresh.postsCollected()).isEqualTo(3);
		});
		// Refreshed, it is still a Stopped Handle: it is not collected until restarted.
		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.status").isEqualTo("STOPPED");
	}

	/** The gap ADR 0009 accepts: with its Authorization Expired, the Handle has no owner's token to refresh with. */
	@Test
	void aHandleWhoseAuthorizationExpiredGetsNoRetentionRefresh() {
		long handle = addYouTubeHandle("@NBA");
		long authorization = authorizations.authorize(handle, "owner-access-token", "owner-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));
		collect(handle, true);
		authorizations.expire(authorization, clock.instant());
		int requestsBefore = platformApi.requestsReceived();

		clock.advance(Duration.ofDays(26));

		assertThat(scheduler.wakeUp()).isEmpty();
		assertThat(platformApi.requestsReceived()).isEqualTo(requestsBefore);
	}

	@Test
	void plainHandlesGetNoRetentionRefresh() {
		long handle = addYouTubeHandle("@NBA");
		collect(handle, false);
		int requestsBefore = platformApi.requestsReceived();

		clock.advance(Duration.ofDays(26));

		assertThat(scheduler.wakeUp()).isEmpty();
		assertThat(platformApi.requestsReceived()).isEqualTo(requestsBefore);
	}

	@Test
	void aRetentionRefreshWaitsForTheCollectionRunsQueuedOnItsPlatform() {
		long authorized = authorizedYouTubeHandle("@NBA");
		collect(authorized, true);
		long other = addYouTubeHandle("@Lakers", "UCLakersChannelForTests000");
		clock.advance(Duration.ofDays(26));
		ManualRuns.start(admin, Map.of("handleId", other));

		// The other Handle's run ends at its first call; only which run goes first matters here.
		platformApi.enqueueRecorded("youtube/channels-for-handle-unknown.json");
		List<CollectionRun> first = scheduler.wakeUp();
		enqueueRefresh(VideosAnswer.NONE);
		List<CollectionRun> second = scheduler.wakeUp();

		assertThat(first).extracting(CollectionRun::kind).containsExactly(CollectionRunKind.MANUAL);
		assertThat(second).extracting(CollectionRun::kind).containsExactly(CollectionRunKind.RETENTION_REFRESH);
	}

	/** The refresh's videos.list answer: as recorded, or without the oldest video. */
	private enum VideosAnswer {
		NONE, WITHOUT_OLDEST_VIDEO
	}

	private void enqueueRefresh(VideosAnswer edit) {
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/videos.json",
				edit == VideosAnswer.NONE ? json -> json : RetentionRefreshTest::withoutOldestVideo);
		platformApi.enqueueRecorded("youtube/analytics-video-report.json");
	}

	private static String withoutOldestVideo(String videos) {
		JsonMapper mapper = JsonMapper.builder().build();
		ObjectNode answer = (ObjectNode) mapper.readTree(videos);
		answer.withArray("items").removeIf(item -> OLDEST_VIDEO.equals(item.path("id").asString()));
		return answer.toString();
	}

	private long authorizedYouTubeHandle(String name) {
		long handle = addYouTubeHandle(name);
		authorizations.authorize(handle, "owner-access-token", "owner-refresh-token",
				TestClock.START.plus(Duration.ofDays(3 * 365)));
		return handle;
	}

	private long addYouTubeHandle(String name) {
		return addYouTubeHandle(name, "UCWJ2lWNubArHWmf3FIHbfcQ");
	}

	private long addYouTubeHandle(String name, String channelId) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json",
				json -> json.replace("UCWJ2lWNubArHWmf3FIHbfcQ", channelId));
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

	private void enqueueHarvest(boolean authorized) {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
		if (authorized) {
			platformApi.enqueueRecorded("youtube/analytics-video-report.json");
		}
	}

	private void collect(long handle, boolean authorized) {
		enqueueHarvest(authorized);
		manualRuns.run(admin, handle);
	}
}
