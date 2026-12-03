package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.MockResponse;

/**
 * A Manual Run on one YouTube Handle: the Harvest is stored as Raw Payloads, normalized into Posts, Metric
 * Snapshots and a Handle Snapshot, and shows up in the Handle's Runs and Posts tabs.
 */
@AppTest
@ExtendWith(OutputCaptureExtension.class)
class CollectionRunControllerTest {

	private static final String TOP_PLAYS = "Xq8VlTnD2aA";
	private static final String POSTGAME_SHOW = "Lw3pQmZ7cFo";
	private static final String BUZZER_BEATERS = "Rt5nYb0kJeU";

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Autowired
	TestClock clock;

	@Autowired
	CollectedRows collectedRows;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Test
	void anOperatorsManualRunEndsCompletedWithItsCostAndIsListedOnTheRunsTab() {
		long handle = nbaHandle();
		queueTheNbaHarvest();

		signedInAs(Role.OPERATOR).post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.handleId").isEqualTo(handle)
				.jsonPath("$.kind").isEqualTo("MANUAL")
				.jsonPath("$.status").isEqualTo("COMPLETED")
				.jsonPath("$.trackingWindowDays").isEqualTo(youTubeSettings.defaultTrackingWindowDays())
				.jsonPath("$.cost").isEqualTo(4)
				.jsonPath("$.postsCollected").isEqualTo(3)
				.jsonPath("$.startedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$.endedAt").isEqualTo("2026-01-01T00:00:00Z");

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].status").isEqualTo("COMPLETED")
				.jsonPath("$[0].cost").isEqualTo(4)
				.jsonPath("$[0].followers").isEqualTo(23400000)
				.jsonPath("$[0].postCount").isEqualTo(61234);
	}

	@Test
	void everyFetchIsStoredAsARawPayloadOfTheRun() {
		long handle = nbaHandle();
		queueTheNbaHarvest();

		long run = startRun(signedInAs(Role.ADMIN), handle);

		assertThat(collectedRows.rawPayloadsOfRun(run)).containsExactlyInAnyOrder(
				"youtube PUBLIC channels.list v3 2026-01-01T00:00:00Z post=null channel=UCWJ2lWNubArHWmf3FIHbfcQ",
				"youtube PUBLIC videos.list v3 2026-01-01T00:00:00Z post=" + TOP_PLAYS + " video=" + TOP_PLAYS,
				"youtube PUBLIC videos.list v3 2026-01-01T00:00:00Z post=" + POSTGAME_SHOW + " video=" + POSTGAME_SHOW,
				"youtube PUBLIC videos.list v3 2026-01-01T00:00:00Z post=" + BUZZER_BEATERS + " video="
						+ BUZZER_BEATERS);
	}

	@Test
	void thePostsTabListsTheHandlesPostsNewestFirstWithTheirLatestMetrics() {
		long handle = nbaHandle();
		queueTheNbaHarvest();
		startRun(signedInAs(Role.ADMIN), handle);

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[0].platformPostId").isEqualTo(TOP_PLAYS)
				.jsonPath("$[0].title").isEqualTo("Top 10 Plays of the Night | December 30, 2025")
				.jsonPath("$[0].text").isEqualTo("Check out the top plays from Tuesday night's action.")
				.jsonPath("$[0].publishedAt").isEqualTo("2025-12-31T18:00:05Z")
				.jsonPath("$[0].permalink").isEqualTo("https://www.youtube.com/watch?v=" + TOP_PLAYS)
				.jsonPath("$[0].thumbnailUrl").isEqualTo("https://i.ytimg.com/vi/" + TOP_PLAYS + "/hqdefault.jpg")
				.jsonPath("$[0].mediaUrl").value(nullValue())
				.jsonPath("$[0].postType").isEqualTo("VIDEO")
				.jsonPath("$[0].nativeType").isEqualTo("youtube#video")
				.jsonPath("$[0].durationSeconds").isEqualTo(252)
				.jsonPath("$[0].metricSnapshots").isEqualTo(1)
				.jsonPath("$[0].latestMetrics.label").isEqualTo("PUBLIC")
				.jsonPath("$[0].latestMetrics.views").isEqualTo(1523004)
				.jsonPath("$[0].latestMetrics.likes").isEqualTo(40211)
				.jsonPath("$[0].latestMetrics.comments").isEqualTo(2310)
				.jsonPath("$[0].latestMetrics.shares").value(nullValue())
				.jsonPath("$[0].latestMetrics.reach").value(nullValue())
				.jsonPath("$[1].platformPostId").isEqualTo(POSTGAME_SHOW)
				.jsonPath("$[1].postType").isEqualTo("LIVE")
				.jsonPath("$[1].durationSeconds").isEqualTo(3723)
				// YouTube left the like count out: not given, never 0.
				.jsonPath("$[1].latestMetrics.likes").value(nullValue())
				.jsonPath("$[1].latestMetrics.views").isEqualTo(88412)
				.jsonPath("$[2].platformPostId").isEqualTo(BUZZER_BEATERS);
	}

	@Test
	void everyRunRescansTheWindowUpdatingKnownPostsInPlaceWithANewMetricSnapshotEach() {
		long handle = nbaHandle();
		WebTestClient admin = signedInAs(Role.ADMIN);
		queueTheNbaHarvest();
		startRun(admin, handle);
		clock.advance(Duration.ofHours(6));
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueueRecorded("youtube/videos.json", videos -> videos
				.replace("\"viewCount\": \"1523004\"", "\"viewCount\": \"1600000\"")
				.replace("Top 10 Plays of the Night", "Top 10 Plays of the Night (updated)"));

		startRun(admin, handle);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[0].title").isEqualTo("Top 10 Plays of the Night (updated) | December 30, 2025")
				.jsonPath("$[0].metricSnapshots").isEqualTo(2)
				.jsonPath("$[0].latestMetrics.views").isEqualTo(1600000)
				.jsonPath("$[0].latestMetrics.observedAt").isEqualTo("2026-01-01T06:00:00Z")
				.jsonPath("$[2].metricSnapshots").isEqualTo(2);
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].startedAt").isEqualTo("2026-01-01T06:00:00Z");
	}

	@Test
	void aValueTheNormalizerCannotReadIsLeftNotGivenWithAWarning(CapturedOutput output) {
		long handle = nbaHandle();
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueueRecorded("youtube/videos.json", videos -> videos
				.replace("\"viewCount\": \"1523004\"", "\"viewCount\": \"about 1.5M\"")
				.replace("\"duration\": \"PT4M12S\"", "\"duration\": \"four minutes\""));

		WebTestClient admin = signedInAs(Role.ADMIN);
		startRun(admin, handle);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[0].latestMetrics.views").value(nullValue())
				.jsonPath("$[0].latestMetrics.likes").isEqualTo(40211)
				.jsonPath("$[0].durationSeconds").value(nullValue());
		assertThat(output.getOut()).contains("/statistics/viewCount").contains("four minutes");
	}

	@Test
	void aPostThatFailsToNormalizeIsLoggedAndSkippedWhileTheRunGoesOn(CapturedOutput output) {
		long handle = nbaHandle();
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		// The same video twice in one answer: its second Metric Snapshot for this run is refused.
		platformApi.enqueueRecorded("youtube/videos.json",
				videos -> videos.replace("\"id\": \"" + BUZZER_BEATERS + "\"", "\"id\": \"" + TOP_PLAYS + "\""));

		WebTestClient admin = signedInAs(Role.ADMIN);
		admin.post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.status").isEqualTo("COMPLETED")
				.jsonPath("$.postsCollected").isEqualTo(2);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].metricSnapshots").isEqualTo(1);
		assertThat(output.getOut()).contains("Could not normalize").contains(TOP_PLAYS);
	}

	@Test
	void aRunThatRunsOutOfUnitsEndsPartialKeepingWhatItCollected() {
		long handle = nbaHandle();
		useUpAllButTwoUnits();
		queueTheNbaHarvest();

		long run = signedInAs(Role.OPERATOR).post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isCreated()
				.expectBody(RunId.class).returnResult().getResponseBody().id();

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].status").isEqualTo("PARTIAL")
				.jsonPath("$[0].cost").isEqualTo(2)
				.jsonPath("$[0].postsCollected").isEqualTo(0)
				.jsonPath("$[0].followers").isEqualTo(23400000);
		assertThat(collectedRows.rawPayloadsOfRun(run)).containsExactly(
				"youtube PUBLIC channels.list v3 2026-01-01T00:00:00Z post=null channel=UCWJ2lWNubArHWmf3FIHbfcQ");
		assertThat(platformApi.requestsReceived()).as("the add lookup, channels.list and one playlist page")
				.isEqualTo(3);
	}

	@Test
	void afterMidnightPacificAPartialHandleGetsAFreshRunFromTheStart() {
		long handle = nbaHandle();
		useUpAllButTwoUnits();
		queueTheNbaHarvest();
		WebTestClient operator = signedInAs(Role.OPERATOR);
		startRun(operator, handle);
		platformApi.reset();
		clock.setInstant(Instant.parse("2026-01-01T08:00:00Z"));
		queueTheNbaHarvest();

		operator.post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.status").isEqualTo("COMPLETED")
				.jsonPath("$.cost").isEqualTo(4)
				.jsonPath("$.postsCollected").isEqualTo(3);
		operator.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[0].metricSnapshots").isEqualTo(1);
	}

	@Test
	void aRunWhosePlatformCallFailsEndsFailed() {
		long handle = nbaHandle();
		platformApi.enqueue(new MockResponse.Builder().code(503).body("{}").build());

		signedInAs(Role.ADMIN).post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.status").isEqualTo("FAILED")
				.jsonPath("$.endedAt").isEqualTo("2026-01-01T00:00:00Z");
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "OPERATOR", "ADMIN" })
	void operatorsAndAdminsMayStartAManualRun(Role role) {
		long handle = nbaHandle();
		queueTheNbaHarvest();

		signedInAs(role).post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isCreated();
	}

	@Test
	void viewersMayNotStartAManualRun() {
		long handle = nbaHandle();
		int requestsBefore = platformApi.requestsReceived();

		signedInAs(Role.VIEWER).post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
		assertThat(platformApi.requestsReceived()).as("no call to YouTube").isEqualTo(requestsBefore);
	}

	@Test
	void aRunOnAHandleThatDoesNotExistIsNotFound() {
		signedInAs(Role.ADMIN).post().uri("/api/handles/{id}/runs", 999).exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void theHandlePageReadsOneHandle() {
		long handle = nbaHandle();

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.name").isEqualTo("@NBA")
				.jsonPath("$.brandName").isEqualTo("NBA");
	}

	/** Signed in, with a CSRF token on every change. */
	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}

	private long nbaHandle() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		return HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
	}

	/** Spends today's units through the Rate Limit counter, as earlier runs would have. */
	private void useUpAllButTwoUnits() {
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.MANUAL)
				.charge(youTubeSettings.rateLimit().dailyCap() - 2)
				.block();
	}

	private void queueTheNbaHarvest() {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
	}

	static long startRun(WebTestClient client, long handle) {
		return client.post().uri("/api/handles/{id}/runs", handle).exchange()
				.expectStatus().isCreated()
				.expectBody(RunId.class)
				.returnResult()
				.getResponseBody()
				.id();
	}

	record RunId(long id) {
	}
}
