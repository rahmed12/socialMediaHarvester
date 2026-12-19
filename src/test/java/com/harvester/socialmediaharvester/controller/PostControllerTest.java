package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.support.NbaRecordings.BUZZER_BEATERS;
import static com.harvester.socialmediaharvester.support.NbaRecordings.POSTGAME_SHOW;
import static com.harvester.socialmediaharvester.support.NbaRecordings.TOP_PLAYS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.Handles;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.NbaRecordings;
import com.harvester.socialmediaharvester.support.PostRows;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * Browsing Posts: a Handle's Posts tab and the Posts screen filter and sort, and a Post opens in the side panel with
 * its Metric Snapshots; only Admins get its latest Raw Payload.
 */
@AppTest
class PostControllerTest {

	private static final String WNBA_SUFFIX = "-wnba";
	private static final UnaryOperator<String> AS_THE_WNBA_HANDLE = NbaRecordings.asAnotherHandle(WNBA_SUFFIX);
	private static final String TOP_PLAYS_RECORDED_COMMENTS = "2310";
	private static final String POSTGAME_SHOW_RECORDED_COMMENTS = "512";
	private static final String BUZZER_BEATERS_RECORDED_COMMENTS = "980";
	private static final String MORE_COMMENTS_THAN_ANY_RECORDED = "5000";
	private static final String PLATFORM_WITHOUT_A_PLUG_IN = "vine";
	private static final String MOVE_POST_TO_PLATFORM =
			"UPDATE post SET platform_key = :platform WHERE platform_post_id = :post";

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	Handles handles;

	@Autowired
	TestClock clock;

	@Autowired
	PostRows postRows;

	@Autowired
	DatabaseClient database;

	private WebTestClient viewer;
	private WebTestClient admin;

	@Test
	void eachPostOfTheHandlesTabSaysWhetherItIsTrackedFrozenOrUnavailable() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		postRows.markUnavailable(BUZZER_BEATERS, Instant.parse("2026-01-05T00:00:00Z")).block();
		// 14-day Tracking Window: on Jan 12 the Postgame Show (Dec 28) has left it, Top Plays (Dec 31) has not.
		clock.setInstant(Instant.parse("2026-01-12T00:00:00Z"));

		viewer().get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[*].platformPostId").isEqualTo(List.of(TOP_PLAYS, POSTGAME_SHOW, BUZZER_BEATERS))
				.jsonPath("$[*].state").isEqualTo(List.of("TRACKED", "FROZEN", "UNAVAILABLE"))
				.jsonPath("$[0].handleId").isEqualTo(handle)
				.jsonPath("$[0].handleName").isEqualTo("@NBA")
				.jsonPath("$[0].brandName").isEqualTo("NBA")
				.jsonPath("$[0].platform").isEqualTo("youtube")
				.jsonPath("$[0].platformName").isEqualTo("YouTube");
	}

	@Test
	void aHandlesOwnTrackingWindowDecidesWhichOfItsPostsAreTracked() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		long otherHandle = harvestedHandle("WNBA", "@WNBA", AS_THE_WNBA_HANDLE);
		clock.setInstant(Instant.parse("2026-01-12T00:00:00Z"));

		admin().put().uri("/api/handles/{id}/tracking-window", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("days", 20)).exchange()
				.expectStatus().isOk();

		// 20 days back from Jan 12 reach Dec 23: the Postgame Show (Dec 28) is Tracked again, the Buzzer Beaters
		// (Dec 20) are not. The other Handle keeps YouTube's 14 days.
		viewer().get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody().jsonPath("$[*].state").isEqualTo(List.of("TRACKED", "TRACKED", "FROZEN"));
		viewer().get().uri("/api/handles/{id}/posts", otherHandle).exchange()
				.expectBody().jsonPath("$[*].state").isEqualTo(List.of("TRACKED", "FROZEN", "FROZEN"));
		viewer().get().uri("/api/posts/{id}", postId(handle, POSTGAME_SHOW)).exchange()
				.expectBody().jsonPath("$.state").isEqualTo("TRACKED");
	}

	@Test
	void aPostOnAPlatformWithNoDefaultTrackingWindowIsFrozenWhateverItsHandlesWindow() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		admin().put().uri("/api/handles/{id}/tracking-window", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("days", 20)).exchange()
				.expectStatus().isOk();
		database.sql(MOVE_POST_TO_PLATFORM)
				.bind("platform", PLATFORM_WITHOUT_A_PLUG_IN)
				.bind("post", TOP_PLAYS)
				.then().block();

		viewer().get().uri("/api/posts/{id}", postId(handle, TOP_PLAYS)).exchange()
				.expectBody()
				.jsonPath("$.platform").isEqualTo(PLATFORM_WITHOUT_A_PLUG_IN)
				.jsonPath("$.state").isEqualTo("FROZEN");
	}

	@Test
	void theHandlesTabFiltersByState() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		postRows.markUnavailable(BUZZER_BEATERS, Instant.parse("2026-01-05T00:00:00Z")).block();
		clock.setInstant(Instant.parse("2026-01-12T00:00:00Z"));

		assertPostsOf("/api/handles/" + handle + "/posts?state=TRACKED", TOP_PLAYS);
		assertPostsOf("/api/handles/" + handle + "/posts?state=FROZEN", POSTGAME_SHOW);
		assertPostsOf("/api/handles/" + handle + "/posts?state=UNAVAILABLE", BUZZER_BEATERS);
	}

	@Test
	void theHandlesTabFiltersByPostTypeAndPublishedDates() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		String posts = "/api/handles/" + handle + "/posts";

		assertPostsOf(posts + "?postType=LIVE", POSTGAME_SHOW);
		assertPostsOf(posts + "?postType=VIDEO", TOP_PLAYS, BUZZER_BEATERS);
		// Both dates count: a Post published on either day is in.
		assertPostsOf(posts + "?publishedFrom=2025-12-28&publishedTo=2025-12-31", TOP_PLAYS, POSTGAME_SHOW);
		assertPostsOf(posts + "?publishedTo=2025-12-27", BUZZER_BEATERS);
		assertPostsOf(posts + "?postType=VIDEO&publishedFrom=2025-12-21", TOP_PLAYS);
	}

	@Test
	void theHandlesTabSortsByPublishedTimeOrALatestMetric() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		String posts = "/api/handles/" + handle + "/posts";

		assertPostsOf(posts, TOP_PLAYS, POSTGAME_SHOW, BUZZER_BEATERS);
		assertPostsOf(posts + "?sort=OLDEST", BUZZER_BEATERS, POSTGAME_SHOW, TOP_PLAYS);
		assertPostsOf(posts + "?sort=MOST_VIEWS", TOP_PLAYS, BUZZER_BEATERS, POSTGAME_SHOW);
		// The Postgame Show's likes are not given: it sorts last, not as 0.
		assertPostsOf(posts + "?sort=MOST_LIKES", TOP_PLAYS, BUZZER_BEATERS, POSTGAME_SHOW);
	}

	@Test
	void theHandlesTabSortsByTheLatestCommentCountAndBreaksTiesNewestFirst() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		clock.advance(Duration.ofHours(6));
		handles.queueYouTubeHarvest(videos -> videos
				.replace(commentCount(POSTGAME_SHOW_RECORDED_COMMENTS), commentCount(MORE_COMMENTS_THAN_ANY_RECORDED))
				.replace(commentCount(BUZZER_BEATERS_RECORDED_COMMENTS), commentCount(TOP_PLAYS_RECORDED_COMMENTS)));
		manualRuns.run(admin(), handle);

		assertPostsOf("/api/handles/" + handle + "/posts?sort=MOST_COMMENTS", POSTGAME_SHOW, TOP_PLAYS,
				BUZZER_BEATERS);
	}

	@Test
	void anUnknownFilterValueIsABadRequest() {
		viewer().get().uri("/api/posts?state=ARCHIVED").exchange()
				.expectStatus().isBadRequest();
		viewer().get().uri("/api/posts?publishedFrom=yesterday").exchange()
				.expectStatus().isBadRequest();
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/posts", "/api/handles/%d/posts" })
	void aPublishedRangeThatStartsAfterItEndsIsABadRequest(String list) {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());

		viewer().get().uri(list.formatted(handle) + "?publishedFrom=2025-12-31&publishedTo=2025-12-01").exchange()
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail")
				.isEqualTo("publishedFrom (2025-12-31) must be on or before publishedTo (2025-12-01)");
	}

	@Test
	void aPublishedRangeOfOneDayListsThatDaysPosts() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());

		assertPostsOf("/api/posts?publishedFrom=2025-12-28&publishedTo=2025-12-28", POSTGAME_SHOW);
		assertPostsOf("/api/handles/" + handle + "/posts?publishedFrom=2025-12-31&publishedTo=2025-12-31",
				TOP_PLAYS);
	}

	@Test
	void thePostsOfAHandleThatDoesNotExistAreNotFound() {
		viewer().get().uri("/api/handles/{id}/posts", 999).exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void thePostsScreenListsThePostsOfEveryHandleAndFiltersByBrandAndPlatform() {
		long nba = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		long wnba = harvestedHandle("WNBA", "@WNBA", AS_THE_WNBA_HANDLE);
		long wnbaBrand = brandOf(wnba);

		viewer().get().uri("/api/posts").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(6)
				.jsonPath("$[*].handleId").value(new ParameterizedTypeReference<List<Long>>() {
				}, handleIds -> assertThat(handleIds).containsExactlyInAnyOrder(nba, nba, nba, wnba, wnba, wnba));
		assertPostsOf("/api/posts?brandId=" + wnbaBrand, TOP_PLAYS + WNBA_SUFFIX, POSTGAME_SHOW + WNBA_SUFFIX,
				BUZZER_BEATERS + WNBA_SUFFIX);
		assertPostsOf("/api/posts?brandId=" + wnbaBrand + "&postType=LIVE", POSTGAME_SHOW + WNBA_SUFFIX);
		viewer().get().uri("/api/posts?platform=youtube").exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(6);
		viewer().get().uri("/api/posts?platform=facebook").exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void thePostsScreenComesInPages() {
		harvestedHandle("NBA", "@NBA", UnaryOperator.identity());

		assertPostsOf("/api/posts?size=2", TOP_PLAYS, POSTGAME_SHOW);
		assertPostsOf("/api/posts?size=2&page=1", BUZZER_BEATERS);
		viewer().get().uri("/api/posts?size=0").exchange()
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").value(String.class,
						detail -> assertThat(detail).startsWith("Page size must be"));
	}

	@Test
	void aPostOpensWithItsTypeStateLinkAndEveryMetricSnapshotOldestFirst() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		clock.advance(Duration.ofHours(6));
		handles.queueYouTubeHarvest(videos -> videos.replace("\"viewCount\": \"88412\"", "\"viewCount\": \"90000\""));
		manualRuns.run(admin(), handle);
		long post = postId(handle, POSTGAME_SHOW);

		viewer().get().uri("/api/posts/{id}", post).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.platformPostId").isEqualTo(POSTGAME_SHOW)
				.jsonPath("$.postType").isEqualTo("LIVE")
				.jsonPath("$.nativeType").isEqualTo("youtube#video")
				.jsonPath("$.platformName").isEqualTo("YouTube")
				.jsonPath("$.state").isEqualTo("TRACKED")
				.jsonPath("$.permalink").isEqualTo("https://www.youtube.com/watch?v=" + POSTGAME_SHOW)
				.jsonPath("$.handleName").isEqualTo("@NBA")
				.jsonPath("$.metricSnapshots.length()").isEqualTo(2)
				.jsonPath("$.metricSnapshots[0].observedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$.metricSnapshots[0].label").isEqualTo("PUBLIC")
				.jsonPath("$.metricSnapshots[0].views").isEqualTo(88412)
				.jsonPath("$.metricSnapshots[0].likes").isEqualTo(null)
				.jsonPath("$.metricSnapshots[1].observedAt").isEqualTo("2026-01-01T06:00:00Z")
				.jsonPath("$.metricSnapshots[1].views").isEqualTo(90000)
				.jsonPath("$.rawPayload").doesNotExist()
				.jsonPath("$.content").doesNotExist();
	}

	@Test
	void aPostThatDoesNotExistIsNotFound() {
		viewer().get().uri("/api/posts/{id}", 999).exchange()
				.expectStatus().isNotFound()
				.expectBody().jsonPath("$.detail").isEqualTo("Post not found");
	}

	@Test
	void anAdminReadsThePostsLatestRawPayload() {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());
		clock.advance(Duration.ofHours(6));
		handles.queueYouTubeHarvest(
				videos -> videos.replace("\"viewCount\": \"1523004\"", "\"viewCount\": \"1600000\""));
		manualRuns.run(admin(), handle);

		admin().get().uri("/api/posts/{id}/raw-payload", postId(handle, TOP_PLAYS)).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.label").isEqualTo("PUBLIC")
				.jsonPath("$.endpoint").isEqualTo("videos.list")
				.jsonPath("$.apiVersion").isEqualTo("v3")
				.jsonPath("$.fetchedAt").isEqualTo("2026-01-01T06:00:00Z")
				.jsonPath("$.content.id").isEqualTo(TOP_PLAYS)
				.jsonPath("$.content.statistics.viewCount").isEqualTo("1600000");
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "VIEWER", "OPERATOR" })
	void otherRolesAreRefusedTheRawPayload(Role role) {
		long handle = harvestedHandle("NBA", "@NBA", UnaryOperator.identity());

		signIn.asA(role).get().uri("/api/posts/{id}/raw-payload", postId(handle, TOP_PLAYS)).exchange()
				.expectStatus().isForbidden()
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Not available to your role")
				.jsonPath("$.content").doesNotExist();
	}

	private void assertPostsOf(String uri, String... platformPostIds) {
		viewer().get().uri(uri).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[*].platformPostId").isEqualTo(List.of(platformPostIds));
	}

	private static String commentCount(String count) {
		return "\"commentCount\": \"" + count + "\"";
	}

	/** A new Handle under a new Brand, with one Manual Run collected at {@link TestClock#START}. */
	private long harvestedHandle(String brand, String name, UnaryOperator<String> account) {
		return handles.harvestedYouTubeHandle(admin(), brand, name, account);
	}

	private long postId(long handle, String platformPostId) {
		List<Map<String, Object>> posts = admin().get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				})
				.returnResult().getResponseBody();
		return posts.stream()
				.filter(post -> platformPostId.equals(post.get("platformPostId")))
				.map(post -> ((Number) post.get("id")).longValue())
				.findFirst()
				.orElseThrow();
	}

	private long brandOf(long handle) {
		Map<?, ?> found = viewer().get().uri("/api/handles/{id}", handle).exchange()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) found.get("brandId")).longValue();
	}

	private WebTestClient viewer() {
		if (viewer == null) {
			viewer = signIn.asA(Role.VIEWER);
		}
		return viewer;
	}

	private WebTestClient admin() {
		if (admin == null) {
			admin = signIn.asA(Role.ADMIN).mutateWith(csrf());
		}
		return admin;
	}
}
