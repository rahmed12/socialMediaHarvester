package com.harvester.socialmediaharvester.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** The shape of every API error, checked without booting the app. */
class ApiProblemsTest {

	private final ApiProblems problems = new ApiProblems(ServerCodecConfigurer.create());

	@Test
	void signInRequiredIsA401ProblemSayingSignIn() {
		MockServerWebExchange exchange = apiRequest("/api/me");

		StepVerifier.create(problems.writeSignInRequired(exchange)).verifyComplete();

		assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(exchange.getResponse().getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
		StepVerifier.create(body(exchange))
				.assertNext(json -> assertThat(json).contains("\"status\":401", "\"title\":\"Unauthorized\"",
						"\"detail\":\"Sign in\"", "\"instance\":\"/api/me\""))
				.verifyComplete();
	}

	@Test
	void anErrorResponseKeepsItsStatusAndHeadersButNotItsMessage() {
		MockServerWebExchange exchange = apiRequest("/api/reports/7");

		StepVerifier.create(problems.writeFailure(exchange,
				new ResponseStatusException(HttpStatus.NOT_FOUND, "no row in user_account for 7"))).verifyComplete();

		assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(exchange.getResponse().getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
		StepVerifier.create(body(exchange))
				.assertNext(json -> assertThat(json)
						.contains("\"status\":404", "\"title\":\"Not Found\"", "\"instance\":\"/api/reports/7\"")
						.doesNotContain("user_account").doesNotContain("detail"))
				.verifyComplete();
	}

	@Test
	void anyUnauthorizedErrorResponseIsTheSignInProblem() {
		MockServerWebExchange exchange = apiRequest("/api/me");

		StepVerifier.create(problems.writeFailure(exchange,
				new ResponseStatusException(HttpStatus.UNAUTHORIZED, "token expired"))).verifyComplete();

		assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		StepVerifier.create(body(exchange))
				.assertNext(json -> assertThat(json)
						.contains("\"status\":401", "\"detail\":\"Sign in\"", "\"instance\":\"/api/me\"")
						.doesNotContain("token expired"))
				.verifyComplete();
	}

	@Test
	void anUnexpectedFailureIsA500ThatRevealsNothing() {
		MockServerWebExchange exchange = apiRequest("/api/me");

		StepVerifier.create(problems.writeFailure(exchange,
				new IllegalStateException("SELECT password FROM user_account"))).verifyComplete();

		assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(exchange.getResponse().getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
		StepVerifier.create(body(exchange))
				.assertNext(json -> assertThat(json)
						.contains("\"status\":500", "\"title\":\"Internal Server Error\"", "\"instance\":\"/api/me\"")
						.doesNotContain("SELECT").doesNotContain("password").doesNotContain("detail"))
				.verifyComplete();
	}

	@Test
	void apiRequestsAreThoseUnderApi() {
		assertThat(problems.isApiRequest(apiRequest("/api/me"))).isTrue();
		assertThat(problems.isApiRequest(apiRequest("/api"))).isTrue();
		assertThat(problems.isApiRequest(apiRequest("/apiary"))).isFalse();
		assertThat(problems.isApiRequest(apiRequest("/login"))).isFalse();
	}

	@Test
	void theSecurityMatcherAgreesOnWhatIsAnApiRequest() {
		StepVerifier.create(problems.apiRequests().matches(apiRequest("/api/me")))
				.assertNext(result -> assertThat(result.isMatch()).isTrue()).verifyComplete();
		StepVerifier.create(problems.apiRequests().matches(apiRequest("/login")))
				.assertNext(result -> assertThat(result.isMatch()).isFalse()).verifyComplete();
	}

	private static MockServerWebExchange apiRequest(String path) {
		return MockServerWebExchange.from(MockServerHttpRequest.get(path));
	}

	private static Mono<String> body(MockServerWebExchange exchange) {
		return exchange.getResponse().getBodyAsString();
	}
}
