package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

@AppTest
class AdminSignInTest {

	@Autowired
	WebTestClient client;

	@Autowired
	FirstAdminProperties firstAdmin;

	@Test
	void firstAdminSignsInWithEmailAndPassword() {
		SignIn.as(client, firstAdmin.email(), firstAdmin.password())
				.get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.email").isEqualTo(firstAdmin.email())
				.jsonPath("$.role").isEqualTo("ADMIN");
	}

	@Test
	void signingInLeadsToTheReactApp() {
		ResponseCookie session = SignIn.submit(client, firstAdmin.email(), firstAdmin.password())
				.expectStatus().isFound()
				.expectHeader().location("/")
				.returnResult(Void.class)
				.getResponseCookies().getFirst("SESSION");
		assertThat(session).as("sign-in starts a session").isNotNull();

		client.get().uri("/").cookie(session.getName(), session.getValue()).accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
				.expectBody(String.class).value(page -> assertThat(page).contains("<div id=\"root\"></div>"));
	}

	@Test
	void emailIsMatchedIgnoringCase() {
		SignIn.as(client, firstAdmin.email().toUpperCase(), firstAdmin.password())
				.get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.email").isEqualTo(firstAdmin.email());
	}

	@Test
	void wrongPasswordIsRefused() {
		SignIn.submit(client, firstAdmin.email(), "not-the-password")
				.expectStatus().isFound()
				.expectHeader().location("/login?error");
	}

	@Test
	void unknownEmailIsRefused() {
		SignIn.submit(client, "nobody@harvester.test", firstAdmin.password())
				.expectStatus().isFound()
				.expectHeader().location("/login?error");
	}
}
