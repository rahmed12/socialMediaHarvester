package com.harvester.socialmediaharvester.controller;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** {@code /api/me} for a signed-in person whose user account no longer exists. */
@AppTest
class CurrentUserControllerTest {

	@Autowired
	SignIn signIn;

	@Autowired
	DatabaseClient database;

	@Test
	void aSignedInAccountThatNoLongerExistsMustSignInAgain() {
		WebTestClient signedIn = signIn.asFirstAdmin();
		Map<String, Object> removed = removeAccount(signIn.firstAdminEmail());

		signedIn.get().uri("/api/me").exchange()
				.expectStatus().isUnauthorized()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("Sign in");

		// With the account back, only an ended session can still answer 401.
		restoreAccount(removed);
		signedIn.get().uri("/api/me").exchange()
				.expectStatus().isUnauthorized();
	}

	private Map<String, Object> removeAccount(String email) {
		return database.sql("DELETE FROM user_account WHERE email = :email "
				+ "RETURNING email, password_hash, role, created_at")
				.bind("email", email)
				.fetch().one()
				.blockOptional()
				.orElseThrow(() -> new AssertionError("no account to remove for " + email));
	}

	private void restoreAccount(Map<String, Object> account) {
		database.sql("INSERT INTO user_account (email, password_hash, role, created_at) "
				+ "VALUES (:email, :password_hash, :role, :created_at)")
				.bindValues(account)
				.then()
				.block();
	}
}
