package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;

/**
 * SQL injection in a Posts list's filters is only data: a text filter lists no Posts, any other refuses it. Add each
 * new filter of the Posts lists to {@link #TEXT_FILTERS} or {@link #OTHER_FILTERS}.
 */
@AppTest
class PostListInjectionTest {

	private static final List<String> PAYLOADS = List.of("%') OR 1=1 OR ('", "' OR '1'='1",
			"x'; DROP TABLE post; --", "' UNION SELECT NULL --");
	private static final List<String> TEXT_FILTERS = List.of("platform");
	private static final List<String> OTHER_FILTERS = List.of("brandId", "postType", "state", "publishedFrom",
			"publishedTo", "sort");
	private static final List<String> ENDPOINTS = List.of("/api/posts", "/api/handles/{handle}/posts");

	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String REMOVED_SUFFIX = "-removed";
	private static final int LISTED_POSTS = 3 + 5;

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@ParameterizedTest(name = "{0}?{1}={2}")
	@MethodSource("textFilterCases")
	void anInjectionInATextFilterListsNoPosts(String endpoint, String filter, String payload) {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long youTube = harvestedYouTubeHandle(admin, "@NBA", UnaryOperator.identity());
		harvestedFacebookPage(admin);
		long removed = harvestedYouTubeHandle(admin, "@Removed", PostListInjectionTest::asTheRemovedAccount);
		admin.delete().uri("/api/handles/{id}", removed).exchange().expectStatus().isNoContent();
		WebTestClient viewer = signIn.asA(Role.VIEWER);

		EntityExchangeResult<byte[]> result = viewer.get()
				.uri(uri -> uri.path(endpoint).queryParam(filter, "{payload}")
						.build(Map.of("handle", youTube, "payload", payload)))
				.exchange()
				.expectBody().returnResult();

		HttpStatus status = HttpStatus.valueOf(result.getStatus().value());
		assertThat(status).as("the payload is data: no Posts, or refused")
				.isIn(HttpStatus.OK, HttpStatus.BAD_REQUEST);
		if (status == HttpStatus.OK) {
			assertThat(new String(result.getResponseBodyContent())).as("no Platform has that key").isEqualTo("[]");
		}
		// The post table is still there, with every Post listed and the removed Handle's still hidden.
		viewer.get().uri("/api/posts").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(LISTED_POSTS)
				.jsonPath("$[*].platformPostId").value(everyItem(not(endsWith(REMOVED_SUFFIX))));
	}

	@ParameterizedTest(name = "{0}?{1}={2}")
	@MethodSource("otherFilterCases")
	void anInjectionInAFilterThatIsNotTextIsABadRequest(String endpoint, String filter, String payload) {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long youTube = harvestedYouTubeHandle(admin, "@NBA", UnaryOperator.identity());

		signIn.asA(Role.VIEWER).get()
				.uri(uri -> uri.path(endpoint).queryParam(filter, "{payload}")
						.build(Map.of("handle", youTube, "payload", payload)))
				.exchange()
				.expectStatus().isBadRequest();
	}

	static Stream<Arguments> textFilterCases() {
		return cases(TEXT_FILTERS);
	}

	static Stream<Arguments> otherFilterCases() {
		return cases(OTHER_FILTERS);
	}

	private static Stream<Arguments> cases(List<String> filters) {
		return ENDPOINTS.stream().flatMap(endpoint -> filters.stream().flatMap(
				filter -> PAYLOADS.stream().map(payload -> Arguments.of(endpoint, filter, payload))));
	}

	/** A YouTube Handle under a Brand of its own, with its three Posts collected by a Manual Run. */
	private long harvestedYouTubeHandle(WebTestClient admin, String name, UnaryOperator<String> account) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json", account);
		long handle = addedHandle(admin, "youtube", name);
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording, account);
		}
		manualRuns.run(admin, handle);
		return handle;
	}

	/** Our own Facebook test Page, with its five Posts collected by a Manual Run. */
	private void harvestedFacebookPage(WebTestClient admin) {
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		long handle = addedHandle(admin, "facebook", "@harvestertestpage");
		for (String recording : List.of("me-accounts.json", "page.json", "feed-page-1.json", "feed-page-2.json",
				"reels-page-1.json")) {
			platformApi.enqueueRecorded("facebook/" + recording);
		}
		manualRuns.run(admin, handle);
	}

	private static long addedHandle(WebTestClient admin, String platform, String name) {
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", addBrand(admin, name))
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", platform, "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) added.get("id")).longValue();
	}

	/** The NBA recordings as another channel's, whose videos' ids end in {@link #REMOVED_SUFFIX}. */
	private static String asTheRemovedAccount(String recording) {
		String other = recording.replace(NBA_CHANNEL, "UCO9a_ryN_l7DIDS-VIt-zmw");
		for (String video : List.of("Xq8VlTnD2aA", "Lw3pQmZ7cFo", "Rt5nYb0kJeU")) {
			other = other.replace(video, video + REMOVED_SUFFIX);
		}
		return other;
	}
}
