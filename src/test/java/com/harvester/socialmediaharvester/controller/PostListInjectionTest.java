package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.Handles;
import com.harvester.socialmediaharvester.support.NbaRecordings;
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

	private static final String REMOVED_SUFFIX = "-removed";
	private static final int NBA_POSTS = 3;
	private static final int FACEBOOK_TEST_HANDLE_POSTS = 5;
	private static final int LISTED_POSTS = NBA_POSTS + FACEBOOK_TEST_HANDLE_POSTS;

	@Autowired
	SignIn signIn;

	@Autowired
	Handles handles;

	private long youTube;
	private WebTestClient viewer;

	@BeforeEach
	void postsOfAYouTubeAFacebookAndARemovedHandle() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		youTube = handles.harvestedYouTubeHandle(admin, "NBA", "@NBA", UnaryOperator.identity());
		handles.harvestedFacebookTestHandle(admin, "Harvester");
		long removed = handles.harvestedYouTubeHandle(admin, "Removed", "@Removed",
				NbaRecordings.asAnotherHandle(REMOVED_SUFFIX));
		admin.delete().uri("/api/handles/{id}", removed).exchange().expectStatus().isNoContent();
		viewer = signIn.asA(Role.VIEWER);
	}

	@TestFactory
	Stream<DynamicTest> anInjectionInATextFilterListsNoPosts() {
		return cases(TEXT_FILTERS, (endpoint, filter, payload) -> () -> {
			EntityExchangeResult<byte[]> result = viewer.get()
					.uri(uri -> uri.path(endpoint).queryParam(filter, "{payload}")
							.build(Map.of("handle", youTube, "payload", payload)))
					.exchange()
					.expectBody().returnResult();

			HttpStatus status = HttpStatus.valueOf(result.getStatus().value());
			assertThat(status).as("the payload is data: no Posts, or refused")
					.isIn(HttpStatus.OK, HttpStatus.BAD_REQUEST);
			if (status == HttpStatus.OK) {
				assertThat(new String(result.getResponseBodyContent())).as("no Platform has that key")
						.isEqualTo("[]");
			}
			assertPostsListIntact();
		});
	}

	@TestFactory
	Stream<DynamicTest> anInjectionInAFilterThatIsNotTextIsABadRequest() {
		return cases(OTHER_FILTERS, (endpoint, filter, payload) -> () -> {
			viewer.get()
					.uri(uri -> uri.path(endpoint).queryParam(filter, "{payload}")
							.build(Map.of("handle", youTube, "payload", payload)))
					.exchange()
					.expectStatus().isBadRequest();
			assertPostsListIntact();
		});
	}

	@FunctionalInterface
	private interface Case {

		Executable of(String endpoint, String filter, String payload);
	}

	/** One dynamic test per endpoint, filter and payload, named like {@code /api/posts?sort=' OR '1'='1}. */
	private static Stream<DynamicTest> cases(List<String> filters, Case test) {
		return ENDPOINTS.stream().flatMap(endpoint -> filters.stream().flatMap(
				filter -> PAYLOADS.stream().map(payload -> DynamicTest.dynamicTest(
						endpoint + "?" + filter + "=" + payload, test.of(endpoint, filter, payload)))));
	}

	/** The post table is still there, with every Post listed and the removed Handle's still hidden. */
	private void assertPostsListIntact() {
		viewer.get().uri("/api/posts").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(LISTED_POSTS)
				.jsonPath("$[*].platformPostId").value(new ParameterizedTypeReference<List<String>>() {
				}, platformPostIds -> assertThat(platformPostIds)
						.allSatisfy(platformPostId -> assertThat(platformPostId).doesNotEndWith(REMOVED_SUFFIX)));
	}
}
