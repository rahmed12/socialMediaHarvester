package com.harvester.socialmediaharvester.exception;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** Spring's own web errors raised for a controller come out in the API's problem shape, not Spring's wording. */
@AppTest
class GlobalExceptionHandlerTest {

	@Autowired
	SignIn signIn;

	@Test
	void anAnswerTheRequestCannotAcceptIsAProblemWithoutSpringsWording() {
		signIn.asFirstAdmin().get().uri("/api/me").accept(MediaType.APPLICATION_XML).exchange()
				.expectStatus().isEqualTo(HttpStatus.NOT_ACCEPTABLE)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody()
				.jsonPath("$.status").isEqualTo(406)
				.jsonPath("$.title").isEqualTo("Not Acceptable")
				.jsonPath("$.instance").isEqualTo("/api/me")
				.jsonPath("$.detail").doesNotExist();
	}
}
