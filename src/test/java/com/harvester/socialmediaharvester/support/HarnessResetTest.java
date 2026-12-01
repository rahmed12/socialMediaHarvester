package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.reactive.function.client.WebClient;

import mockwebserver3.MockResponse;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Every app test starts from the same state, whatever the test before it did. The first test
 * leaves a mess behind; the second, run straight after it in the same context, finds none of it.
 */
@AppTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HarnessResetTest {

	private static final String STRAY_EMAIL = "stray.account@harvester.test";

	@Autowired
	Clock clock;

	@Autowired
	TestClock testClock;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	DatabaseClient database;

	@Autowired
	SignIn signIn;

	@Test
	@Order(1)
	void aTestLeavesTheClockTheStubAndTheDatabaseChanged() {
		testClock.advance(Duration.ofDays(3));
		platformApi.enqueue(new MockResponse.Builder().code(200).body("consumed").build());
		platformApi.enqueue(new MockResponse.Builder().code(200).body("left in the queue").build());
		StepVerifier.create(get("/left-unread")).expectNext("consumed").verifyComplete();
		StepVerifier.create(database.sql("DELETE FROM user_account").then()
				.then(database.sql("INSERT INTO user_account (email, password_hash, role, created_at) "
						+ "VALUES (:email, 'not-a-hash', 'VIEWER', now())").bind("email", STRAY_EMAIL).then()))
				.verifyComplete();

		assertThat(clock.instant()).isNotEqualTo(TestClock.START);
	}

	@Test
	@Order(2)
	void theNextTestStartsFromTheResetState() throws InterruptedException {
		assertThat(clock.instant()).isEqualTo(TestClock.START);

		StepVerifier.create(get("/after-reset")).expectNext(PlatformApiStub.NOTHING_QUEUED).verifyComplete();
		assertThat(platformApi.takeRequest().getTarget()).as("the earlier request was dropped").isEqualTo("/after-reset");

		StepVerifier.create(database.sql("SELECT email FROM user_account").map(row -> row.get("email", String.class))
				.all())
				.expectNext(signIn.firstAdminEmail())
				.verifyComplete();
		signIn.asFirstAdmin().get().uri("/api/me").exchange().expectStatus().isOk();
	}

	private Mono<String> get(String path) {
		return WebClient.create(platformApi.baseUrl()).get().uri(path)
				.exchangeToMono(response -> response.bodyToMono(String.class));
	}
}
