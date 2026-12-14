package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.FrontendPage;
import com.harvester.socialmediaharvester.support.SignIn;

/**
 * The Maven build bundles the frontend and Spring Boot serves it: every page path but the API, Actuator, sign-out and
 * the built assets answers with its index page, after signing in unless the page is for people who are not users.
 */
@AppTest
class FrontendTest {

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Test
	void loggedInUserGetsTheFrontendWithItsAssetsReachable() {
		String page = signIn.asFirstAdmin()
				.get().uri("/").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains(FrontendPage.ROOT);
		Matcher script = Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"").matcher(page);
		assertThat(script.find()).as("index.html references a bundled script").isTrue();

		client.get().uri(script.group(1)).exchange()
				.expectStatus().isOk();
	}

	@ParameterizedTest
	@ValueSource(strings = { "/brands", "/brands/1", "/handles", "/handles/1", "/posts" })
	void aViewerOpensTheBrandsHandlesAndPostsPages(String path) {
		signIn.asA(Role.VIEWER).get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	@Test
	void anOperatorOpensTheRateLimitsPage() {
		signIn.asA(Role.OPERATOR).get().uri("/rate-limits").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	@Test
	void anOperatorGetsTheDeletionLogPageButNotItsData() {
		WebTestClient operator = signIn.asA(Role.OPERATOR);
		operator.get().uri("/deletion-log").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
		operator.get().uri("/api/deletion-log").exchange()
				.expectStatus().isForbidden();
	}

	// The page decides from /api/me what to show; the data behind it stays guarded by the API's rules.
	@ParameterizedTest
	@ValueSource(strings = { "/alerts", "/rate-limits", "/collection-runs", "/users", "/deletion-log",
			"/authorizations" })
	void aViewerGetsTheFrontendForEveryPagePath(String path) {
		signIn.asA(Role.VIEWER).get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	@ParameterizedTest
	@ValueSource(strings = { "/users", "/no-such-page", "/brands/1/no-such-tab", "/apis", "/connections" })
	void anAppRouteAndAnUnknownPagePathBothGetTheFrontend(String path) {
		signIn.asFirstAdmin().get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	@Test
	void aSignedOutPageRequestGoesToSignIn() {
		client.get().uri("/no-such-page").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isFound()
				.expectHeader().location("/login?next=%2Fno-such-page");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/connect/no-such-link", "/connect/accounts", "/connect/problem",
			"/data-deletion/no-such-code" })
	void theConnectAndDataDeletionPagesAreTheFrontendWithoutSigningIn(String path) {
		client.get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	@Test
	void thePlatformsReturnToTheConnectCallbackNotTheFrontend() {
		client.get().uri("/connect/callback/youtube?code=c&state=s").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isSeeOther()
				.expectHeader().location("/connect/problem");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/assets/no-such-file.js", "/favicon.ico", "/actuator/no-such-endpoint",
			"/api/no-such-thing" })
	void anUnknownAssetActuatorOrApiPathIsNotFound(String path) {
		signIn.asFirstAdmin().get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isNotFound()
				.expectBody(String.class).value(page -> assertThat(page).doesNotContain(FrontendPage.ROOT));
	}

	@Test
	void anUnknownApiPathIsANotFoundProblem() {
		signIn.asFirstAdmin().get().uri("/api/no-such-thing").accept(MediaType.APPLICATION_JSON).exchange()
				.expectStatus().isNotFound()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody()
				.jsonPath("$.status").isEqualTo(404)
				.jsonPath("$.title").isEqualTo("Not Found")
				.jsonPath("$.instance").isEqualTo("/api/no-such-thing");
	}

	@Test
	void signingOutAnswersWithoutRedirecting() {
		signIn.asFirstAdmin().mutateWith(csrf()).post().uri("/logout").exchange()
				.expectStatus().isNoContent()
				.expectHeader().doesNotExist("Location");
	}
}
