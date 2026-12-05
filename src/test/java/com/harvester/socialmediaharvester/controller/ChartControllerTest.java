package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.HandleRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * Handle and Brand charts: per day, each Post's latest Metric Snapshot as of that day, summed over the Handle's
 * Posts, whatever the time between Collection Runs, the Private total of a metric preferred over the Public one;
 * followers straight from Handle Snapshots.
 */
@AppTest
class ChartControllerTest {

	private static final String BUZZER_BEATERS = "Rt5nYb0kJeU";

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	HandleRows handleRows;

	@Autowired
	AuthorizationRows authorizationRows;

	@Test
	void theHandleChartSumsEachPostsLatestSnapshotPerDayCarryingFrozenPostsForward() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = addYouTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", UnaryOperator.identity());
		queueHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		manualRuns.run(admin, handle);
		// Four days later the buzzer-beater video is past the 14-day Tracking Window: Frozen, no new snapshot.
		clock.advance(Duration.ofDays(4).plusHours(9));
		queueHarvest(channel -> channel.replace("\"subscriberCount\": \"23400000\"",
				"\"subscriberCount\": \"23500000\""), videos -> withoutBuzzerBeaters(videos)
						.replace("\"viewCount\": \"1523004\"", "\"viewCount\": \"1600000\""));
		manualRuns.run(admin, handle);
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[2].platformPostId").isEqualTo(BUZZER_BEATERS)
				.jsonPath("$[2].metricSnapshots").isEqualTo(1);

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/charts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.metrics.length()").isEqualTo(5)
				.jsonPath("$.metrics[0].day").isEqualTo("2026-01-01")
				.jsonPath("$.metrics[0].views").isEqualTo(1523004 + 88412 + 640200)
				// One video left its like count out: the others are summed, never a 0 for it.
				.jsonPath("$.metrics[0].likes").isEqualTo(40211 + 15020)
				.jsonPath("$.metrics[0].comments").isEqualTo(2310 + 512 + 980)
				.jsonPath("$.metrics[0].shares").value(nullValue())
				.jsonPath("$.metrics[3].day").isEqualTo("2026-01-04")
				.jsonPath("$.metrics[3].views").isEqualTo(1523004 + 88412 + 640200)
				.jsonPath("$.metrics[4].day").isEqualTo("2026-01-05")
				.jsonPath("$.metrics[4].views").isEqualTo(1600000 + 88412 + 640200)
				.jsonPath("$.metrics[4].comments").isEqualTo(2310 + 512 + 980)
				.jsonPath("$.followers.length()").isEqualTo(2)
				.jsonPath("$.followers[0].observedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$.followers[0].followers").isEqualTo(23400000)
				.jsonPath("$.followers[1].observedAt").isEqualTo("2026-01-05T09:00:00Z")
				.jsonPath("$.followers[1].followers").isEqualTo(23500000)
				.jsonPath("$.followers[1].postCount").isEqualTo(61234);
	}

	@Test
	void aDayWithSeveralRunsTakesEachPostsLatestSnapshotOfThatDay() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = addYouTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", UnaryOperator.identity());
		queueHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		manualRuns.run(admin, handle);
		clock.advance(Duration.ofHours(17));
		queueHarvest(UnaryOperator.identity(),
				videos -> videos.replace("\"viewCount\": \"1523004\"", "\"viewCount\": \"1600000\""));
		manualRuns.run(admin, handle);

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/charts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.metrics.length()").isEqualTo(1)
				.jsonPath("$.metrics[0].views").isEqualTo(1600000 + 88412 + 640200)
				.jsonPath("$.followers.length()").isEqualTo(2);
	}

	@Test
	void aHandleWithoutSnapshotsHasEmptyCharts() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = addYouTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", UnaryOperator.identity());

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/charts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.metrics.length()").isEqualTo(0)
				.jsonPath("$.followers.length()").isEqualTo(0);
	}

	@Test
	void theChartsOfAHandleThatDoesNotExistAreNotFound() {
		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/charts", 999).exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void theBrandChartHasOneChartPerPlatformWithItsHandlesSideBySideAndNoTotal() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long nba = addYouTubeHandle(admin, brand, "@NBA", UnaryOperator.identity());
		UnaryOperator<String> asNbaTv = NbaTv::rename;
		long nbaTv = addYouTubeHandle(admin, brand, "@NBATV", asNbaTv);
		queueHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		manualRuns.run(admin, nba);
		clock.advance(Duration.ofDays(1));
		queueHarvest(asNbaTv, asNbaTv);
		manualRuns.run(admin, nbaTv);
		handleRows.markStopped(nbaTv).block();

		signedInAs(Role.VIEWER).get().uri("/api/brands/{id}/charts", brand).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].platformKey").isEqualTo("youtube")
				.jsonPath("$[0].platformName").isEqualTo("YouTube")
				.jsonPath("$[0].days").isEqualTo(List.of("2026-01-01", "2026-01-02"))
				.jsonPath("$[0].handles.length()").isEqualTo(2)
				.jsonPath("$[0].handles[0].handleId").isEqualTo(nba)
				.jsonPath("$[0].handles[0].name").isEqualTo("@NBA")
				.jsonPath("$[0].handles[0].views[0]").isEqualTo(1523004 + 88412 + 640200)
				.jsonPath("$[0].handles[0].views[1]").isEqualTo(1523004 + 88412 + 640200)
				.jsonPath("$[0].handles[0].likes[1]").isEqualTo(40211 + 15020)
				.jsonPath("$[0].handles[0].comments[1]").isEqualTo(2310 + 512 + 980)
				.jsonPath("$[0].handles[1].handleId").isEqualTo(nbaTv)
				.jsonPath("$[0].handles[1].views[0]").value(nullValue())
				.jsonPath("$[0].handles[1].views[1]").isEqualTo(1523004 + 88412 + 640200)
				.jsonPath("$[0].total").doesNotExist();
	}

	@Test
	void eachMetricOnEachDayIsThePrivateValueWhenGivenOtherwiseThePublicOneNeverSummed() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long handle = addYouTubeHandle(admin, brand, "@NBA", UnaryOperator.identity());
		queueHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		manualRuns.run(admin, handle);
		clock.advance(Duration.ofDays(1));
		authorizationRows.authorize(handle, "ya29.owner-token-for-chart-test", "1//refresh-token-for-chart-test",
				clock.instant().plus(Duration.ofHours(1)));
		queueHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		platformApi.enqueueRecorded("youtube/analytics-video-report.json");
		manualRuns.run(admin, handle);

		WebTestClient viewer = signedInAs(Role.VIEWER);
		viewer.get().uri("/api/handles/{id}/charts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.metrics.length()").isEqualTo(2)
				.jsonPath("$.metrics[0].views").isEqualTo(1523004 + 88412 + 640200)
				.jsonPath("$.metrics[0].sources.views").isEqualTo("PUBLIC")
				.jsonPath("$.metrics[0].watchTimeSeconds").value(nullValue())
				.jsonPath("$.metrics[0].sources.watchTimeSeconds").value(nullValue())
				.jsonPath("$.metrics[1].views").isEqualTo(1530112 + 88907 + 641876)
				.jsonPath("$.metrics[1].sources.views").isEqualTo("PRIVATE")
				.jsonPath("$.metrics[1].likes").isEqualTo(40388 + 2104 + 15102)
				.jsonPath("$.metrics[1].comments").isEqualTo(2321 + 515 + 983)
				.jsonPath("$.metrics[1].sources.comments").isEqualTo("PRIVATE")
				.jsonPath("$.metrics[1].shares").isEqualTo(5120 + 388 + 2207)
				.jsonPath("$.metrics[1].watchTimeSeconds").isEqualTo((4021337 + 1205871 + 3044210) * 60)
				.jsonPath("$.metrics[1].sources.watchTimeSeconds").isEqualTo("PRIVATE")
				// Saves are given by neither: no source.
				.jsonPath("$.metrics[1].saves").value(nullValue())
				.jsonPath("$.metrics[1].sources.saves").value(nullValue());
		viewer.get().uri("/api/brands/{id}/charts", brand).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[0].handles[0].views")
				.isEqualTo(List.of(1523004 + 88412 + 640200, 1530112 + 88907 + 641876))
				.jsonPath("$[0].handles[0].sources.views").isEqualTo(List.of("PUBLIC", "PRIVATE"));
	}

	@Test
	void privateValuesReplacePublicOnesPostByPostWhenPrivateDataCoversOnlySomePosts() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = addYouTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", UnaryOperator.identity());
		clock.advance(Duration.ofDays(1));
		authorizationRows.authorize(handle, "ya29.owner-token-for-chart-test", "1//refresh-token-for-chart-test",
				clock.instant().plus(Duration.ofHours(1)));
		queueHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		// The Analytics report leaves the buzzer-beater video out: it has Public Data only.
		platformApi.enqueueRecorded("youtube/analytics-video-report.json",
				report -> report.replaceFirst("(?s),\\s*\\[\\s*\"" + BUZZER_BEATERS + "\".*?\\]", ""));
		manualRuns.run(admin, handle);

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/charts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.metrics.length()").isEqualTo(1)
				.jsonPath("$.metrics[0].views").isEqualTo(1530112 + 88907 + 640200)
				.jsonPath("$.metrics[0].sources.views").isEqualTo("MIXED")
				.jsonPath("$.metrics[0].watchTimeSeconds").isEqualTo((4021337 + 1205871) * 60)
				.jsonPath("$.metrics[0].sources.watchTimeSeconds").isEqualTo("PRIVATE");
	}

	@Test
	void aRemovedHandleLeavesTheBrandChart() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long nba = addYouTubeHandle(admin, brand, "@NBA", UnaryOperator.identity());
		queueHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		manualRuns.run(admin, nba);
		admin.delete().uri("/api/handles/{id}", nba).exchange().expectStatus().isNoContent();

		signedInAs(Role.VIEWER).get().uri("/api/brands/{id}/charts", brand).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void theChartsOfABrandThatDoesNotExistAreNotFound() {
		signedInAs(Role.VIEWER).get().uri("/api/brands/{id}/charts", 999).exchange()
				.expectStatus().isNotFound();
	}

	/** Signed in, with a CSRF token on every change. */
	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}

	private long addYouTubeHandle(WebTestClient admin, long brand, String name, UnaryOperator<String> account) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json", account);
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", brand)
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) added.get("id")).longValue();
	}

	private void queueHarvest(UnaryOperator<String> channel, UnaryOperator<String> videos) {
		platformApi.enqueueRecorded("youtube/channels-by-id.json", channel);
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json", channel);
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json", channel);
		platformApi.enqueueRecorded("youtube/videos.json", videos);
	}

	/** The videos answer without the buzzer-beater video, as YouTube gives it once that video is out of the window. */
	private static String withoutBuzzerBeaters(String videos) {
		return videos.replaceFirst("(?s),\\s*\\{\\s*\"kind\": \"youtube#video\",\\s*\"etag\": \"v-" + BUZZER_BEATERS
				+ "\".*?\\n  \\]", "\n  ]");
	}

	/** A second channel of the Brand: the recordings with other channel and video ids. */
	private static final class NbaTv {

		static String rename(String recording) {
			return recording.replace("WJ2lWNubArHWmf3FIHbfcQ", "TVnbaTVnbaTVnbaTVnbaTV")
					.replace("Xq8VlTnD2aA", "TVq8VlTnD2a")
					.replace("Lw3pQmZ7cFo", "TVw3pQmZ7cF")
					.replace("Rt5nYb0kJeU", "TVt5nYb0kJe")
					.replace("Hg2cWs9aPzM", "TVg2cWs9aPz");
		}
	}
}
