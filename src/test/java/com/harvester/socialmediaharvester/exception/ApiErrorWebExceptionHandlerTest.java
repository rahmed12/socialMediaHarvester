package com.harvester.socialmediaharvester.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockAuthentication;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockUser;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** Errors that never reach a controller, or that no advice handles, still answer API requests with a ProblemDetail. */
@AppTest
class ApiErrorWebExceptionHandlerTest {

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Test
	void anUnknownApiPathIsAProblemDetail() {
		// An Admin, since an API path without its own rule is Admin-only (SecurityConfig).
		signIn.asFirstAdmin().get().uri("/api/does-not-exist").accept(MediaType.APPLICATION_JSON).exchange()
				.expectStatus().isNotFound()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	void anUnsupportedMethodIsAProblemDetailNamingTheAllowedMethods() {
		signIn.asFirstAdmin().mutateWith(csrf()).delete().uri("/api/me").exchange()
				.expectStatus().isEqualTo(HttpStatus.METHOD_NOT_ALLOWED)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectHeader().exists("Allow");
	}

	@Test
	void anUnexpectedFailureIsA500ThatRevealsNothing() {
		// A principal that is not a UserDetails reaches /api/me as null, so the controller fails unexpectedly.
		client.mutateWith(mockAuthentication(new TestingAuthenticationToken("not-user-details", null, "ROLE_ADMIN")))
				.get().uri("/api/me").exchange()
				.expectStatus().isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody(String.class)
				.value(body -> assertThat(body).doesNotContain("detail").doesNotContain("Exception")
						.doesNotContain("principal").doesNotContain("getUsername"));
	}

	@Test
	void pageErrorsAreLeftToTheDefaultHandling() {
		client.mutateWith(mockUser()).get().uri("/assets/no-such-file.js").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isNotFound()
				.expectHeader().value("Content-Type",
						contentType -> assertThat(contentType)
								.doesNotContain(MediaType.APPLICATION_PROBLEM_JSON_VALUE));
	}
}
