package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.service.UserAccountService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.UserAccountRows;

import reactor.test.StepVerifier;

/** {@code /api/me}: who is signed in, by username, and a signed-in person whose user account no longer exists. */
@AppTest
class CurrentUserControllerTest {

	private static final String EMAIL = "leaving.viewer@harvester.test";
	private static final String PASSWORD = "leaving-viewer-password";

	@Autowired
	SignIn signIn;

	@Autowired
	UserAccountService accounts;

	@Autowired
	UserAccountRows rows;

	@Test
	void theSignedInUserIsNamedByUsernameAndTheirEmailIsNeverSent() {
		StepVerifier.create(accounts.create(EMAIL, "Leaving_Viewer", PASSWORD, Role.VIEWER))
				.expectNextCount(1).verifyComplete();

		signIn.as(EMAIL, PASSWORD).get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.username").isEqualTo("Leaving_Viewer")
				.jsonPath("$.role").isEqualTo("VIEWER")
				.consumeWith(body -> assertThat(new String(body.getResponseBodyContent(), StandardCharsets.UTF_8))
						.doesNotContain("@").doesNotContainIgnoringCase(EMAIL));
	}

	@Test
	void aSignedInAccountThatNoLongerExistsMustSignInAgain() {
		StepVerifier.create(accounts.create(EMAIL, "leaving.viewer", PASSWORD, Role.VIEWER))
				.expectNextCount(1).verifyComplete();
		WebTestClient signedIn = signIn.as(EMAIL, PASSWORD);
		StepVerifier.create(rows.delete(EMAIL)).expectNext(1L).verifyComplete();

		signedIn.get().uri("/api/me").exchange()
				.expectStatus().isUnauthorized()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo(ApiProblems.SIGN_IN);

		// With an account of that email back, only an ended session can still answer 401.
		StepVerifier.create(accounts.create(EMAIL, "leaving.viewer", PASSWORD, Role.VIEWER))
				.expectNextCount(1).verifyComplete();
		signedIn.get().uri("/api/me").exchange()
				.expectStatus().isUnauthorized();
	}
}
