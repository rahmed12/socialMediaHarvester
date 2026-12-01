package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.FluxExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

@AppTest
class AccessTest {

	private static final Pattern CSRF_FIELD = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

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

	@ParameterizedTest
	@ValueSource(strings = { "/", "/index.html", "/actuator/info", "/anything" })
	void pagesRedirectToSignInWithoutSigningIn(String path) {
		client.get().uri(path).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isFound()
				.expectHeader().location("/login");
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
				.expectBody().jsonPath("$.detail").isEqualTo("Sign in");
	}

	@Test
	void aRefusedApiRequestKeepsTheSessionOfSomeoneNotSignedIn() {
		FluxExchangeResult<String> page = client.get().uri("/login").exchange()
				.expectStatus().isOk()
				.returnResult(String.class);
		ResponseCookie session = page.getResponseCookies().getFirst("SESSION");
		assertThat(session).as("loading the sign-in page starts a session").isNotNull();
		Matcher csrf = CSRF_FIELD.matcher(String.join("", page.getResponseBody().collectList().block()));
		assertThat(csrf.find()).as("the sign-in page carries a CSRF token").isTrue();

		client.get().uri("/api/me").cookie(session.getName(), session.getValue()).exchange()
				.expectStatus().isUnauthorized()
				.expectBody().jsonPath("$.detail").isEqualTo("Sign in");

		// The CSRF token lives in the session, so signing in with it proves the session survived.
		client.post().uri("/login").cookie(session.getName(), session.getValue())
				.body(BodyInserters.fromFormData("_csrf", csrf.group(1))
						.with("username", signIn.firstAdminEmail())
						.with("password", signIn.firstAdminPassword()))
				.exchange()
				.expectStatus().isFound()
				.expectHeader().location("/");
	}
}
