package com.harvester.socialmediaharvester.controller;

import static org.hamcrest.Matchers.nullValue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.config.PurgeProperties;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.service.PurgeService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * The Deletion Log & purge screen (Admin): the last and next purge, and each due time's outcome, Missed ones
 * included. The purge is due daily at {@code harvester.purge.hour-utc}.
 */
@AppTest
class PurgeControllerTest {

	@Autowired
	PurgeService purges;

	@Autowired
	PurgeProperties settings;

	@Autowired
	SignIn signIn;

	@Autowired
	TestClock clock;

	@Test
	void beforeAnyPurgeTheNextOneIsTheLatestDueTime() {
		clock.setInstant(at(1, 0).minus(Duration.ofMinutes(1)));

		signIn.asA(Role.ADMIN).get().uri("/api/purges").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.lastPurge").value(nullValue())
				.jsonPath("$.nextPurgeAt").isEqualTo(at(0, 0).toString())
				.jsonPath("$.recentRuns").isEmpty();
	}

	@Test
	void thePurgeRunsOnceADayAtTheConfiguredUtcHour() {
		clock.setInstant(at(0, 5));
		StepVerifier.create(purges.runIfDue())
				.expectNextMatches(run -> run.scheduledFor().equals(at(0, 0)))
				.verifyComplete();

		clock.setInstant(at(1, 0).minusSeconds(1));
		StepVerifier.create(purges.runIfDue()).verifyComplete();

		clock.setInstant(at(1, 0));
		StepVerifier.create(purges.runIfDue())
				.expectNextMatches(run -> run.scheduledFor().equals(at(1, 0)))
				.verifyComplete();

		signIn.asA(Role.ADMIN).get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.lastPurge.scheduledFor").isEqualTo(at(1, 0).toString())
				.jsonPath("$.lastPurge.status").isEqualTo("SUCCEEDED")
				.jsonPath("$.lastPurge.startedAt").isEqualTo(at(1, 0).toString())
				.jsonPath("$.nextPurgeAt").isEqualTo(at(2, 0).toString())
				.jsonPath("$.recentRuns[*].status").isEqualTo(List.of("SUCCEEDED", "SUCCEEDED"));
	}

	@Test
	void dueTimesThatPassedWithoutAPurgeAreRecordedAsMissed() {
		clock.setInstant(at(0, 0));
		purges.runIfDue().block();

		clock.setInstant(at(3, 2));
		StepVerifier.create(purges.runIfDue())
				.expectNextMatches(run -> run.scheduledFor().equals(at(3, 0)))
				.verifyComplete();

		signIn.asA(Role.ADMIN).get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.lastPurge.scheduledFor").isEqualTo(at(3, 0).toString())
				.jsonPath("$.recentRuns[*].status").isEqualTo(List.of("SUCCEEDED", "MISSED", "MISSED", "SUCCEEDED"))
				.jsonPath("$.recentRuns[1].scheduledFor").isEqualTo(at(2, 0).toString())
				.jsonPath("$.recentRuns[1].startedAt").value(nullValue());
	}

	@Test
	void onlyAdminsSeeTheDeletionLogAndThePurges() {
		WebTestClient operator = signIn.asA(Role.OPERATOR);

		operator.get().uri("/api/purges").exchange()
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
		operator.get().uri("/api/deletion-log").exchange()
				.expectStatus().isForbidden();
		signIn.asA(Role.ADMIN).get().uri("/api/deletion-log").exchange()
				.expectStatus().isOk();
	}

	/** The purge's due time on the given day after {@link TestClock#START}, plus some minutes. */
	private Instant at(int day, int minutes) {
		return TestClock.START.plus(Duration.ofDays(day))
				.plus(Duration.ofHours(settings.hourUtc()))
				.plus(Duration.ofMinutes(minutes));
	}
}
