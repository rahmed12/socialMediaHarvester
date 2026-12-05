package com.harvester.socialmediaharvester.controller;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** The Users screen's API: Admins add users, change roles, reset passwords and disable users. */
@AppTest
class UserControllerTest {

	private static final String EMAIL = "new.viewer@harvester.test";
	private static final String TEMPORARY_PASSWORD = "temporary-password-1";

	@Autowired
	SignIn signIn;

	@Test
	void anAdminAddsAUserWhoCanThenSignInWithTheTemporaryPassword() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());

		admin.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", EMAIL, "temporaryPassword", TEMPORARY_PASSWORD, "role", "VIEWER"))
				.exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.email").isEqualTo(EMAIL)
				.jsonPath("$.role").isEqualTo("VIEWER")
				.jsonPath("$.disabled").isEqualTo(false)
				.jsonPath("$.passwordHash").doesNotExist();

		signIn.as(EMAIL, TEMPORARY_PASSWORD).get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.role").isEqualTo("VIEWER");
	}

	@Test
	void aDisabledUserCannotSignIn() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);

		admin.post().uri("/api/users/{id}/disable", id).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.disabled").isEqualTo(true);

		signIn.submit(EMAIL, TEMPORARY_PASSWORD)
				.expectStatus().isFound()
				.expectHeader().location("/login?error");
	}

	@Test
	void aDisabledUserStillSignedInMustSignInAgain() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);
		WebTestClient viewer = signIn.as(EMAIL, TEMPORARY_PASSWORD);

		admin.post().uri("/api/users/{id}/disable", id).exchange().expectStatus().isOk();

		viewer.get().uri("/api/me").exchange()
				.expectStatus().isUnauthorized();
	}

	@Test
	void anAdminChangesARole() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);

		admin.put().uri("/api/users/{id}/role", id).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("role", "OPERATOR"))
				.exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.role").isEqualTo("OPERATOR");

		signIn.as(EMAIL, TEMPORARY_PASSWORD).get().uri("/api/me").exchange()
				.expectBody().jsonPath("$.role").isEqualTo("OPERATOR");
	}

	@Test
	void anAdminResetsAPassword() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);

		admin.put().uri("/api/users/{id}/password", id).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("temporaryPassword", "another-temporary-2"))
				.exchange()
				.expectStatus().isNoContent();

		signIn.submit(EMAIL, TEMPORARY_PASSWORD).expectHeader().location("/login?error");
		signIn.as(EMAIL, "another-temporary-2");
	}

	@Test
	void anAdminSeesEveryUser() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		addViewer(admin);

		admin.get().uri("/api/users").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].email").isEqualTo(signIn.firstAdminEmail())
				.jsonPath("$[1].email").isEqualTo(EMAIL)
				.jsonPath("$[1].role").isEqualTo("VIEWER");
	}

	@Test
	void anEmailAlreadyInUseIsAConflict() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		addViewer(admin);

		admin.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", EMAIL.toUpperCase(), "temporaryPassword", TEMPORARY_PASSWORD,
						"role", "ADMIN"))
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	void anUnknownUserIsNotFound() {
		signIn.asFirstAdmin().mutateWith(csrf())
				.post().uri("/api/users/{id}/disable", 999_999).exchange()
				.expectStatus().isNotFound()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	void aTooShortTemporaryPasswordIsRefused() {
		signIn.asFirstAdmin().mutateWith(csrf())
				.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", EMAIL, "temporaryPassword", "short", "role", "VIEWER"))
				.exchange()
				.expectStatus().isBadRequest();
	}

	private long addViewer(WebTestClient admin) {
		Number id = admin.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", EMAIL, "temporaryPassword", TEMPORARY_PASSWORD, "role", "VIEWER"))
				.exchange()
				.expectStatus().isCreated()
				.expectBody(UserId.class).returnResult().getResponseBody().id();
		return id.longValue();
	}

	private record UserId(Long id) {
	}
}
