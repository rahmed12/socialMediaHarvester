package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.FrontendPage;
import com.harvester.socialmediaharvester.support.SignIn;

@AppTest
class AdminSignInTest {

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Test
	void firstAdminSignsInWithEmailAndPassword() {
		signIn.asFirstAdmin()
				.get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.username").isEqualTo(signIn.firstAdminUsername())
				.jsonPath("$.role").isEqualTo("ADMIN")
				.jsonPath("$.email").doesNotExist();
	}

	@Test
	void signingInOpensTheFrontend() {
		ResponseCookie session = signIn.submitAsFirstAdmin()
				.expectStatus().isNoContent()
				.returnResult(Void.class)
				.getResponseCookies().getFirst("SESSION");
		assertThat(session).as("sign-in starts a session").isNotNull();

		client.get().uri("/").cookie(session.getName(), session.getValue()).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	@Test
	void emailIsMatchedIgnoringCase() {
		signIn.as(signIn.firstAdminEmail().toUpperCase(), signIn.firstAdminPassword())
				.get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo(signIn.firstAdminUsername());
	}

	@Test
	void spacesAroundTheEmailAreIgnored() {
		signIn.as("  " + signIn.firstAdminEmail().toUpperCase() + " ", signIn.firstAdminPassword())
				.get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo(signIn.firstAdminUsername());
	}

	@Test
	void wrongPasswordIsRefused() {
		signIn.submit(signIn.firstAdminEmail(), "not-the-password")
				.expectStatus().isUnauthorized();
	}

	@Test
	void unknownEmailIsRefused() {
		signIn.submit("nobody@harvester.test", signIn.firstAdminPassword())
				.expectStatus().isUnauthorized();
	}
}
