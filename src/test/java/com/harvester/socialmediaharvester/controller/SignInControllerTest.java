package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** The sign-in page's messages, CSRF field and the security headers and cookie flags around it. */
@AppTest
class SignInControllerTest {

	@Autowired
	WebTestClient client;

	@Autowired
	FirstAdminProperties firstAdmin;

	@Test
	void aFailedSignInShowsOneMessageForAnyWrongEmailOrPassword() {
		assertThat(page("/login?error")).contains("Wrong email or password.").doesNotContain("signed out");
	}

	@Test
	void signingOutShowsTheSignedOutMessage() {
		assertThat(page("/login?logout")).contains("You have been signed out.").doesNotContain("Wrong email");
	}

	@Test
	void theFormCarriesTheCsrfToken() {
		assertThat(page("/login")).containsPattern("<input type=\"hidden\" name=\"_csrf\" value=\"[^\"<>]+\">");
	}

	@Test
	void requestValuesAreNeverReflectedIntoThePage() {
		assertThat(page("/login?error=<script>alert(1)</script>&logout=<b>x</b>"))
				.doesNotContain("<script>").doesNotContain("alert(1)").doesNotContain("<b>x</b>");
	}

	@Test
	void signingInWithoutTheCsrfTokenIsRefused() {
		client.post().uri("/login")
				.body(BodyInserters.fromFormData("username", firstAdmin.email()).with("password", firstAdmin.password()))
				.exchange()
				.expectStatus().isForbidden();
	}

	@Test
	void thePageIsServedWithSpringSecurityDefaultHeaders() {
		client.get().uri("/login").exchange()
				.expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
				.expectHeader().valueEquals("X-Frame-Options", "DENY")
				.expectHeader().valueMatches("Cache-Control", ".*no-store.*");
	}

	@Test
	void theSessionCookieIsHiddenFromScriptsAndOtherSites() {
		ResponseCookie session = SignIn.submit(client, firstAdmin.email(), firstAdmin.password())
				.returnResult(Void.class).getResponseCookies().getFirst("SESSION");

		assertThat(session).isNotNull();
		assertThat(session.isHttpOnly()).isTrue();
		assertThat(session.getSameSite()).isEqualTo("Lax");
	}

	private String page(String uri) {
		return client.get().uri(uri).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
	}
}
