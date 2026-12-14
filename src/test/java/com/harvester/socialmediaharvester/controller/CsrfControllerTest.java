package com.harvester.socialmediaharvester.controller;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** The frontend sends the session's CSRF token with every change it asks for. */
@AppTest
class CsrfControllerTest {

	@Autowired
	SignIn signIn;

	@Test
	void theTokenFromTheApiLetsTheFrontendMakeAChange() {
		WebTestClient admin = signIn.asFirstAdmin();
		EntityExchangeResult<CsrfToken> answer = admin.get().uri("/api/csrf").exchange()
				.expectStatus().isOk()
				.expectBody(CsrfToken.class).returnResult();
		CsrfToken csrf = answer.getResponseBody();
		// Saving a new token renews the session id, as a browser would pick up from Set-Cookie.
		ResponseCookie renewed = answer.getResponseCookies().getFirst("SESSION");
		WebTestClient browser = renewed == null ? admin
				: admin.mutate().defaultCookies(cookies -> cookies.set(renewed.getName(), renewed.getValue())).build();

		browser.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.header(csrf.headerName(), csrf.token())
				.bodyValue(Map.of("email", "csrf.viewer@harvester.test", "username", "csrf.viewer",
						"temporaryPassword", "temporary-password-1",
						"role", "VIEWER"))
				.exchange()
				.expectStatus().isCreated();
	}

	@Test
	void aChangeWithoutTheTokenIsRefused() {
		signIn.asFirstAdmin().post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", "csrf.viewer@harvester.test", "username", "csrf.viewer",
						"temporaryPassword", "temporary-password-1",
						"role", "VIEWER"))
				.exchange()
				.expectStatus().isForbidden();
	}

	private record CsrfToken(String headerName, String token) {
	}
}
