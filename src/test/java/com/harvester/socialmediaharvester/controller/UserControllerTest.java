package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** The Users screen's API: Admins add users, change roles, reset passwords and disable users. */
@AppTest
class UserControllerTest {

	private static final String EMAIL = "new.viewer@harvester.test";
	private static final String USERNAME = "New.Viewer";
	private static final String TEMPORARY_PASSWORD = "temporary-password-1";

	@Autowired
	SignIn signIn;

	@Test
	void anAdminAddsAUserWhoCanThenSignInWithTheTemporaryPassword() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());

		admin.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(newViewer(EMAIL, USERNAME))
				.exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.username").isEqualTo(USERNAME)
				.jsonPath("$.role").isEqualTo("VIEWER")
				.jsonPath("$.disabled").isEqualTo(false)
				.jsonPath("$.passwordHash").doesNotExist()
				.consumeWith(noEmail(EMAIL));

		signIn.as(EMAIL, TEMPORARY_PASSWORD).get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.username").isEqualTo(USERNAME)
				.jsonPath("$.role").isEqualTo("VIEWER");
	}

	@Test
	void aDisabledUserCannotSignIn() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);

		admin.post().uri("/api/users/{id}/disable", id).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.disabled").isEqualTo(true)
				.consumeWith(noEmail(EMAIL));

		signIn.submit(EMAIL, TEMPORARY_PASSWORD)
				.expectStatus().isUnauthorized();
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
				.expectBody().jsonPath("$.role").isEqualTo("OPERATOR")
				.consumeWith(noEmail(EMAIL));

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

		signIn.submit(EMAIL, TEMPORARY_PASSWORD).expectStatus().isUnauthorized();
		signIn.as(EMAIL, "another-temporary-2");
	}

	@Test
	void anAdminRenamesAUserWhoStillSignsInWithTheirEmailAndPassword() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);

		rename(admin, id, "Renamed_Viewer-2")
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.id").isEqualTo(id)
				.jsonPath("$.username").isEqualTo("Renamed_Viewer-2")
				.jsonPath("$.role").isEqualTo("VIEWER")
				.consumeWith(noEmail(EMAIL));

		signIn.as(EMAIL, TEMPORARY_PASSWORD).get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo("Renamed_Viewer-2");
	}

	@Test
	void renamingToAUsernameTakenInAnyCapitalsIsAConflictNamingIt() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);
		String taken = signIn.firstAdminUsername().toUpperCase();

		rename(admin, id, taken)
				.expectStatus().isEqualTo(409)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("The username " + taken + " is already in use");

		signIn.as(EMAIL, TEMPORARY_PASSWORD).get().uri("/api/me").exchange()
				.expectBody().jsonPath("$.username").isEqualTo(USERNAME);
	}

	@Test
	void renamingAUserToTheirOwnNameInOtherCapitalsIsAllowed() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);

		rename(admin, id, USERNAME.toLowerCase())
				.expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo(USERNAME.toLowerCase());
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "new@viewer", "new viewer", "a-username-longer-than-thirty-chars" })
	void renamingToAnInvalidUsernameIsAValidationProblem(String username) {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long id = addViewer(admin);

		rename(admin, id, username)
				.expectStatus().isBadRequest()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);

		signIn.as(EMAIL, TEMPORARY_PASSWORD).get().uri("/api/me").exchange()
				.expectBody().jsonPath("$.username").isEqualTo(USERNAME);
	}

	@Test
	void renamingAnUnknownUserIsNotFound() {
		rename(signIn.asFirstAdmin().mutateWith(csrf()), 999_999, "anyone")
				.expectStatus().isNotFound()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	void renamingWithoutTheCsrfTokenIsRefused() {
		WebTestClient admin = signIn.asFirstAdmin();
		long id = addViewer(admin.mutateWith(csrf()));

		rename(admin, id, "no-token").expectStatus().isForbidden();
	}

	@ParameterizedTest
	@ValueSource(strings = { "VIEWER", "OPERATOR" })
	void onlyAnAdminRenames(Role role) {
		long id = addViewer(signIn.asFirstAdmin().mutateWith(csrf()));

		rename(signIn.asA(role).mutateWith(csrf()), id, "taken.over")
				.expectStatus().isForbidden();
	}

	@Test
	void anAdminSeesEveryUser() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		addViewer(admin);

		admin.get().uri("/api/users").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].username").isEqualTo(signIn.firstAdminUsername())
				.jsonPath("$[1].username").isEqualTo(USERNAME)
				.jsonPath("$[1].role").isEqualTo("VIEWER")
				.jsonPath("$[1].id").isNumber()
				.jsonPath("$[1].disabled").isEqualTo(false)
				.jsonPath("$[1].createdAt").isNotEmpty()
				.consumeWith(noEmail(EMAIL, signIn.firstAdminEmail()));
	}

	@Test
	void anEmailAlreadyInUseIsAConflict() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		addViewer(admin);

		admin.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", EMAIL.toUpperCase(), "username", "someone.else",
						"temporaryPassword", TEMPORARY_PASSWORD, "role", "ADMIN"))
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	void aUsernameAlreadyInUseInAnyCapitalsIsAConflictNamingIt() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		addViewer(admin);

		admin.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(newViewer("someone.else@harvester.test", "nEW.vIEWER"))
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("The username nEW.vIEWER is already in use");

		signIn.submit("someone.else@harvester.test", TEMPORARY_PASSWORD).expectStatus().isUnauthorized();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "new@viewer", "new viewer", "new+viewer", "a-username-longer-than-thirty-chars" })
	void anInvalidUsernameIsAValidationProblem(String username) {
		signIn.asFirstAdmin().mutateWith(csrf())
				.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(newViewer(EMAIL, username))
				.exchange()
				.expectStatus().isBadRequest()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);

		signIn.submit(EMAIL, TEMPORARY_PASSWORD).expectStatus().isUnauthorized();
	}

	@Test
	void aMissingUsernameIsAValidationProblem() {
		signIn.asFirstAdmin().mutateWith(csrf())
				.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", EMAIL, "temporaryPassword", TEMPORARY_PASSWORD, "role", "VIEWER"))
				.exchange()
				.expectStatus().isBadRequest()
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
				.bodyValue(Map.of("email", EMAIL, "username", USERNAME, "temporaryPassword", "short", "role", "VIEWER"))
				.exchange()
				.expectStatus().isBadRequest();
	}

	private long addViewer(WebTestClient admin) {
		Number id = admin.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(newViewer(EMAIL, USERNAME))
				.exchange()
				.expectStatus().isCreated()
				.expectBody(UserId.class).returnResult().getResponseBody().id();
		return id.longValue();
	}

	private static WebTestClient.ResponseSpec rename(WebTestClient admin, long id, String username) {
		return admin.put().uri("/api/users/{id}/username", id).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("username", username))
				.exchange();
	}

	private static Map<String, String> newViewer(String email, String username) {
		return Map.of("email", email, "username", username, "temporaryPassword", TEMPORARY_PASSWORD, "role", "VIEWER");
	}

	/** No email reaches the browser: neither the given addresses nor any "@" at all. */
	private static Consumer<EntityExchangeResult<byte[]>> noEmail(String... emails) {
		return result -> {
			String body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);
			assertThat(body).doesNotContain("@");
			for (String email : emails) {
				assertThat(body).doesNotContainIgnoringCase(email);
			}
		};
	}

	private record UserId(Long id) {
	}
}
