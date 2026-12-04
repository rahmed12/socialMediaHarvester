package com.harvester.socialmediaharvester.support;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.service.UserAccountService;

/**
 * Signs in through the real sign-in form and hands back a client carrying the session.
 * The harness puts the first Admin back before every app test, so {@link #asFirstAdmin()} always works.
 */
public final class SignIn {

	private static final String MEMBER_PASSWORD = "team-member-test-password";

	private final WebTestClient client;
	private final FirstAdminProperties firstAdmin;
	private final UserAccountService accounts;

	SignIn(WebTestClient client, FirstAdminProperties firstAdmin, UserAccountService accounts) {
		this.client = client;
		this.firstAdmin = firstAdmin;
		this.accounts = accounts;
	}

	/**
	 * Signs in as someone with this role: the first Admin for {@link Role#ADMIN}, otherwise a new account made
	 * through the user-account module. Call it once per role in a test.
	 */
	public WebTestClient asA(Role role) {
		if (role == Role.ADMIN) {
			return asFirstAdmin();
		}
		String email = role.name().toLowerCase() + ".member@harvester.test";
		// Setup on the JUnit thread, so blocking is fine.
		accounts.create(email, MEMBER_PASSWORD, role).block();
		return as(email, MEMBER_PASSWORD);
	}

	public WebTestClient asFirstAdmin() {
		return as(firstAdmin.email(), firstAdmin.password().reveal());
	}

	public WebTestClient as(String email, String password) {
		ResponseCookie session = submit(email, password)
				.expectStatus().isFound()
				.expectHeader().location("/")
				.returnResult(Void.class)
				.getResponseCookies().getFirst("SESSION");
		if (session == null) {
			throw new AssertionError("sign-in as " + email + " did not start a session");
		}
		return client.mutate().defaultCookie(session.getName(), session.getValue()).build();
	}

	/** Submits the sign-in form with a CSRF token and leaves checking the answer to the test. */
	public WebTestClient.ResponseSpec submit(String email, String password) {
		return client.mutateWith(csrf()).post().uri("/login")
				.body(BodyInserters.fromFormData("username", email).with("password", password))
				.exchange();
	}

	/**
	 * Submits the sign-in form inside an existing session, with the CSRF token that session was given,
	 * and leaves checking the answer to the test.
	 */
	public WebTestClient.ResponseSpec submit(ResponseCookie session, String csrfToken, String email,
			String password) {
		return client.post().uri("/login").cookie(session.getName(), session.getValue())
				.body(BodyInserters.fromFormData("_csrf", csrfToken).with("username", email).with("password", password))
				.exchange();
	}

	/** Submits the sign-in form as the first Admin, with the right password. */
	public WebTestClient.ResponseSpec submitAsFirstAdmin() {
		return submit(firstAdmin.email(), firstAdmin.password().reveal());
	}

	public String firstAdminEmail() {
		return firstAdmin.email();
	}

	public String firstAdminPassword() {
		return firstAdmin.password().reveal();
	}
}
