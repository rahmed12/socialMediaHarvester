package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.FrontendPage;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.SignIn.Visit;

/**
 * Spring Security's form sign-in and sign-out answer the frontend without redirecting: 204 when they worked, and
 * otherwise a problem whose wording the frontend shows. The frontend draws the sign-in page and does all navigation.
 */
@AppTest
class SignInAndOutTest {

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Test
	void theRightEmailAndPasswordSignInUnderANewSessionId() {
		Visit visit = signIn.visitSignedOut();

		ResponseCookie session = signIn.submit(visit, signIn.firstAdminEmail(), signIn.firstAdminPassword())
				.expectStatus().isNoContent()
				.expectBody().isEmpty()
				.getResponseCookies().getFirst("SESSION");

		assertThat(session).as("sign-in hands out a session cookie").isNotNull();
		assertThat(session.getValue()).as("a new session id").isNotEqualTo(visit.session().getValue());
		client.get().uri("/api/me").cookie(session.getName(), session.getValue()).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo(signIn.firstAdminUsername());
	}

	@Test
	void aWrongPasswordAndAnUnknownEmailGetTheSameSignInProblem() {
		String wrongPassword = refusal(signIn.firstAdminEmail(), "not-the-password");
		String unknownEmail = refusal("nobody@harvester.test", signIn.firstAdminPassword());

		assertThat(wrongPassword).contains("\"detail\":\"" + ApiProblems.WRONG_EMAIL_OR_PASSWORD + "\"")
				.isEqualTo(unknownEmail);
	}

	@Test
	void signingInWithoutTheCsrfTokenIsRefused() {
		client.post().uri("/login")
				.body(BodyInserters.fromFormData("username", signIn.firstAdminEmail())
						.with("password", signIn.firstAdminPassword()))
				.exchange()
				.expectStatus().isForbidden()
				.expectBody(String.class)
				.value(body -> assertThat(body).doesNotContain(ApiProblems.COULD_NOT_SIGN_OUT));
	}

	@Test
	void signingOutEndsTheSession() {
		Visit signedIn = signIn.visitSignedInAsFirstAdmin();

		signIn.signOut(signedIn)
				.expectStatus().isNoContent()
				.expectBody().isEmpty();

		client.get().uri("/api/me").cookie(signedIn.session().getName(), signedIn.session().getValue()).exchange()
				.expectStatus().isUnauthorized();
	}

	@Test
	void signingOutWithoutTheCsrfTokenIsRefusedAndKeepsTheSession() {
		Visit signedIn = signIn.visitSignedInAsFirstAdmin();

		client.post().uri("/logout").cookie(signedIn.session().getName(), signedIn.session().getValue()).exchange()
				.expectStatus().isForbidden()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo(ApiProblems.COULD_NOT_SIGN_OUT);

		client.get().uri("/api/me").cookie(signedIn.session().getName(), signedIn.session().getValue()).exchange()
				.expectStatus().isOk();
	}

	@Test
	void theSignInPageIsTheFrontend() {
		client.get().uri("/login").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	@Test
	void theSignInPageIsServedWithSpringSecurityDefaultHeaders() {
		client.get().uri("/login").exchange()
				.expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
				.expectHeader().valueEquals("X-Frame-Options", "DENY")
				.expectHeader().valueMatches("Cache-Control", ".*no-store.*");
	}

	@Test
	void theSessionCookieIsHiddenFromScriptsAndOtherSites() {
		ResponseCookie session = signIn.submitAsFirstAdmin()
				.returnResult(Void.class).getResponseCookies().getFirst("SESSION");

		assertThat(session).isNotNull();
		assertThat(session.isHttpOnly()).isTrue();
		assertThat(session.getSameSite()).isEqualTo("Lax");
	}

	private String refusal(String email, String password) {
		return signIn.submit(signIn.visitSignedOut(), email, password)
				.expectStatus().isUnauthorized()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody(String.class).returnResult().getResponseBody();
	}
}
