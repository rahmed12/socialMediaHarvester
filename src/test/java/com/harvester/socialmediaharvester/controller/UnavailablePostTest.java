package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.MockResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A Post becomes an Unavailable Post only when YouTube explicitly says it is gone ({@code videos.list} leaves out a
 * known id), and then gets no new Metric Snapshots. Upcoming premieres and scheduled streams are skipped.
 */
@AppTest
class UnavailablePostTest {

	private static final String TOP_PLAYS = "Xq8VlTnD2aA";
	private static final String POSTGAME_SHOW = "Lw3pQmZ7cFo";
	private static final String TOP_PLAYS_POST = "$[?(@.platformPostId == '" + TOP_PLAYS + "')]";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	private WebTestClient admin;

	private long handle;

	@BeforeEach
	void aHandleWithThreeTrackedPosts() {
		admin = signIn.asA(Role.ADMIN).mutateWith(csrf());
		handle = HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		queueAHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		manualRuns.run(admin, handle);
		clock.advance(Duration.ofHours(6));
	}

	@Test
	void aTrackedPostYouTubeNoLongerReturnsBecomesUnavailableAndGetsNoNewSnapshot() {
		queueAHarvest(withoutPlaylistItem(TOP_PLAYS), withoutVideo(TOP_PLAYS));

		CollectionRun run = manualRuns.run(admin, handle);

		assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED);
		assertThat(run.postsCollected()).isEqualTo(2);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[0].platformPostId").isEqualTo(TOP_PLAYS)
				.jsonPath("$[0].unavailableAt").isEqualTo("2026-01-01T06:00:00Z")
				.jsonPath("$[0].metricSnapshots").isEqualTo(1)
				.jsonPath("$[1].unavailableAt").value(nullValue())
				.jsonPath("$[1].metricSnapshots").isEqualTo(2);
	}

	@Test
	void aTrackedPostWithoutAPublishTimeIsStillFetchedAndCanBecomeUnavailable() {
		queueAHarvest(UnaryOperator.identity(), withoutPublishTime(TOP_PLAYS));
		manualRuns.run(admin, handle);
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath(TOP_PLAYS_POST + ".publishedAt").isEqualTo(Collections.singletonList(null))
				.jsonPath(TOP_PLAYS_POST + ".state").isEqualTo(List.of("TRACKED"));
		clock.advance(Duration.ofHours(6));
		queueAHarvest(withoutPlaylistItem(TOP_PLAYS), withoutVideo(TOP_PLAYS));

		manualRuns.run(admin, handle);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath(TOP_PLAYS_POST + ".unavailableAt").isEqualTo(List.of("2026-01-01T12:00:00Z"));
	}

	@Test
	void aTrackedPostMissingFromTheUploadsPlaylistIsStillFetchedAndStaysAvailable() {
		queueAHarvest(withoutPlaylistItem(TOP_PLAYS), UnaryOperator.identity());

		assertThat(manualRuns.run(admin, handle).postsCollected()).isEqualTo(3);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[0].platformPostId").isEqualTo(TOP_PLAYS)
				.jsonPath("$[0].unavailableAt").value(nullValue())
				.jsonPath("$[0].metricSnapshots").isEqualTo(2);
	}

	@Test
	void postsLeftUnreadBecauseOfTheRateLimitStayAvailable() {
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueue(new MockResponse.Builder().code(403).addHeader("Content-Type", "application/json")
				.body("{\"error\": {\"code\": 403, \"errors\": [{\"reason\": \"quotaExceeded\"}]}}").build());

		assertThat(manualRuns.run(admin, handle).status()).isEqualTo(CollectionRunStatus.PARTIAL);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[?(@.unavailableAt != null)]").isEmpty();
	}

	@Test
	void anUnavailablePostReturnedAgainStaysUnavailableWithoutANewSnapshot() {
		queueAHarvest(withoutPlaylistItem(TOP_PLAYS), withoutVideo(TOP_PLAYS));
		manualRuns.run(admin, handle);
		clock.advance(Duration.ofHours(6));
		queueAHarvest(UnaryOperator.identity(), UnaryOperator.identity());

		assertThat(manualRuns.run(admin, handle).postsCollected()).isEqualTo(2);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[0].unavailableAt").isEqualTo("2026-01-01T06:00:00Z")
				.jsonPath("$[0].metricSnapshots").isEqualTo(1)
				.jsonPath("$[2].metricSnapshots").isEqualTo(3);
	}

	@Test
	void anUpcomingPremiereOrScheduledStreamIsSkippedUntilItIsPublishedOrLive() {
		queueAHarvest(UnaryOperator.identity(), upcoming(POSTGAME_SHOW));

		assertThat(manualRuns.run(admin, handle).postsCollected()).isEqualTo(2);
		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[1].platformPostId").isEqualTo(POSTGAME_SHOW)
				.jsonPath("$[1].metricSnapshots").isEqualTo(1)
				.jsonPath("$[1].unavailableAt").value(nullValue());

		queueAHarvest(UnaryOperator.identity(), UnaryOperator.identity());
		assertThat(manualRuns.run(admin, handle).postsCollected()).isEqualTo(3);
	}

	private void queueAHarvest(UnaryOperator<String> playlistPage1, UnaryOperator<String> videos) {
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json", playlistPage1);
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueueRecorded("youtube/videos.json", videos);
	}

	private static UnaryOperator<String> withoutPlaylistItem(String videoId) {
		return page -> withoutItem(page, item -> videoId.equals(item.at("/contentDetails/videoId").asString()));
	}

	private static UnaryOperator<String> withoutVideo(String videoId) {
		return answer -> withoutItem(answer, item -> videoId.equals(item.path("id").asString()));
	}

	private static UnaryOperator<String> withoutPublishTime(String videoId) {
		return answer -> {
			JsonNode root = JSON.readTree(answer);
			for (JsonNode item : root.path("items")) {
				if (videoId.equals(item.path("id").asString())) {
					((ObjectNode) item.path("snippet")).remove("publishedAt");
				}
			}
			return root.toString();
		};
	}

	private static UnaryOperator<String> upcoming(String videoId) {
		return answer -> {
			JsonNode root = JSON.readTree(answer);
			for (JsonNode item : root.path("items")) {
				if (videoId.equals(item.path("id").asString())) {
					((ObjectNode) item.path("snippet")).put("liveBroadcastContent",
							"upcoming");
				}
			}
			return root.toString();
		};
	}

	private static String withoutItem(String answer, Predicate<JsonNode> isTheItem) {
		JsonNode root = JSON.readTree(answer);
		ArrayNode items = (ArrayNode) root.path("items");
		for (int index = items.size() - 1; index >= 0; index--) {
			if (isTheItem.test(items.get(index))) {
				items.remove(index);
			}
		}
		return root.toString();
	}
}
