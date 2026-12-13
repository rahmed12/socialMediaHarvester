package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.FluxExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.SignIn.Visit;

@AppTest
class AccessTest {

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Test
	void healthIsReachableWithoutSigningIn() {
		client.get().uri("/actuator/health").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.status").isEqualTo("UP");
	}

	@Test
	void healthProbePathsAreReachableWithoutSigningIn() {
		client.get().uri("/actuator/health/liveness").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().value(status -> assertThat(status).as("not redirected to sign in").isNotEqualTo(302));
	}

	@Test
	void anonymousHealthCheckStartsNoSession() {
		FluxExchangeResult<Void> response = client.get().uri("/actuator/health").exchange()
				.expectStatus().isOk()
				.returnResult(Void.class);

		assertThat(response.getResponseCookies()).doesNotContainKey("SESSION");
	}

	@Test
	void signInPageIsReachableWithoutSigningIn() {
		client.get().uri("/login").exchange()
				.expectStatus().isOk();
	}

	@ParameterizedTest
	@ValueSource(strings = { MediaType.TEXT_HTML_VALUE, MediaType.APPLICATION_JSON_VALUE, MediaType.ALL_VALUE })
	void signInPageIsHtmlWhateverTheRequestAccepts(String accept) {
		client.get().uri("/login").header("Accept", accept).exchange()
				.expectStatus().isOk()
				.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML);
	}

	@Test
	void theStartPageRedirectsToSignInWithoutSigningIn() {
		client.get().uri("/").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isFound()
				.expectHeader().location("/login");
	}

	@ParameterizedTest
	@CsvSource({
			"/index.html, /login?next=%2Findex.html",
			"/actuator/info, /login?next=%2Factuator%2Finfo",
			"/brands/7, /login?next=%2Fbrands%2F7",
			"/posts?brand=1, /login?next=%2Fposts" })
	void pagesRedirectToSignInCarryingThePathButNotTheQuery(String path, String location) {
		client.get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isFound()
				.expectHeader().location(location);
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/me", "/api/anything" })
	void apiIsUnauthorizedWithoutSigningIn(String path) {
		client.get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isUnauthorized();
	}

	@ParameterizedTest
	@ValueSource(strings = { MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_HTML_VALUE, MediaType.ALL_VALUE })
	void apiRefusalSaysSignInWhateverTheRequestAccepts(String accept) {
		client.get().uri("/api/me").header("Accept", accept).exchange()
				.expectStatus().isUnauthorized()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo(ApiProblems.SIGN_IN);
	}

	@Test
	void aRefusedApiRequestKeepsTheSessionOfSomeoneNotSignedIn() {
		Visit visit = signIn.visitSignedOut();

		client.get().uri("/api/me").cookie(visit.session().getName(), visit.session().getValue()).exchange()
				.expectStatus().isUnauthorized()
				.expectBody().jsonPath("$.detail").isEqualTo(ApiProblems.SIGN_IN);

		// The CSRF token lives in the session, so signing in with it proves the session survived.
		signIn.submit(visit, signIn.firstAdminEmail(), signIn.firstAdminPassword())
				.expectStatus().isNoContent();
	}
}
