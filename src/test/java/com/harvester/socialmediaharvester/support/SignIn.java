package com.harvester.socialmediaharvester.support;

import static com.harvester.socialmediaharvester.exception.ApiProblems.SIGN_OUT_PATH;
import static com.harvester.socialmediaharvester.security.SignInRedirectEntryPoint.SIGN_IN_PAGE;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.service.UserAccountService;

/**
 * Signs in by posting the email and password to {@code /login} and hands back a client carrying the session.
 * The harness puts the first Admin back before every app test, so {@link #asFirstAdmin()} always works.
 */
public final class SignIn {

	private static final String MEMBER_PASSWORD = "member-test-password";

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
		accounts.create(email, role.name().toLowerCase() + ".member", MEMBER_PASSWORD, role).block();
		return as(email, MEMBER_PASSWORD);
	}

	public WebTestClient asFirstAdmin() {
		return as(firstAdmin.email(), firstAdmin.password().reveal());
	}

	public WebTestClient as(String email, String password) {
		ResponseCookie session = submit(email, password)
				.expectStatus().isNoContent()
				.returnResult(Void.class)
				.getResponseCookies().getFirst("SESSION");
		if (session == null) {
			throw new AssertionError("sign-in as " + email + " did not start a session");
		}
		return client.mutate().defaultCookie(session.getName(), session.getValue()).build();
	}

	/** Submits the sign-in form with a CSRF token and leaves checking the answer to the test. */
	public WebTestClient.ResponseSpec submit(String email, String password) {
		return client.mutateWith(csrf()).post().uri(SIGN_IN_PAGE)
				.body(BodyInserters.fromFormData("username", email).with("password", password))
				.exchange();
	}

	/** A browser's session as the frontend holds it: the session cookie and the CSRF token from {@code /api/csrf}. */
	public record Visit(ResponseCookie session, String csrfHeader, String csrfToken) {
	}

	/** Opens a session without signing in and asks for its CSRF token, as the sign-in page does. */
	public Visit visitSignedOut() {
		EntityExchangeResult<CsrfAnswer> answer = client.get().uri("/api/csrf").exchange()
				.expectStatus().isOk()
				.expectBody(CsrfAnswer.class).returnResult();
		ResponseCookie session = answer.getResponseCookies().getFirst("SESSION");
		if (session == null) {
			throw new AssertionError("asking for a CSRF token did not start a session");
		}
		return new Visit(session, answer.getResponseBody().headerName(), answer.getResponseBody().token());
	}

	/** Signs in as the first Admin inside a visit, then asks for the signed-in session's CSRF token. */
	public Visit visitSignedInAsFirstAdmin() {
		ResponseCookie session = submit(visitSignedOut(), firstAdminEmail(), firstAdminPassword())
				.expectStatus().isNoContent()
				.returnResult(Void.class).getResponseCookies().getFirst("SESSION");
		EntityExchangeResult<CsrfAnswer> answer = client.get().uri("/api/csrf")
				.cookie(session.getName(), session.getValue()).exchange()
				.expectStatus().isOk()
				.expectBody(CsrfAnswer.class).returnResult();
		ResponseCookie renewed = answer.getResponseCookies().getFirst("SESSION");
		return new Visit(renewed == null ? session : renewed, answer.getResponseBody().headerName(),
				answer.getResponseBody().token());
	}

	/** Posts the email and password inside the visit, with its CSRF token in the header, as the frontend does. */
	public WebTestClient.ResponseSpec submit(Visit visit, String email, String password) {
		return client.post().uri(SIGN_IN_PAGE).cookie(visit.session().getName(), visit.session().getValue())
				.header(visit.csrfHeader(), visit.csrfToken())
				.body(BodyInserters.fromFormData("username", email).with("password", password))
				.exchange();
	}

	/** Signs out of the visit's session with its CSRF token, as the frontend does. */
	public WebTestClient.ResponseSpec signOut(Visit visit) {
		return client.post().uri(SIGN_OUT_PATH).cookie(visit.session().getName(), visit.session().getValue())
				.header(visit.csrfHeader(), visit.csrfToken())
				.exchange();
	}

	/** Submits the sign-in form as the first Admin, with the right password. */
	public WebTestClient.ResponseSpec submitAsFirstAdmin() {
		return submit(firstAdmin.email(), firstAdmin.password().reveal());
	}

	public String firstAdminEmail() {
		return firstAdmin.email();
	}

	public String firstAdminUsername() {
		return firstAdmin.username();
	}

	public String firstAdminPassword() {
		return firstAdmin.password().reveal();
	}

	private record CsrfAnswer(String headerName, String token) {
	}
}
