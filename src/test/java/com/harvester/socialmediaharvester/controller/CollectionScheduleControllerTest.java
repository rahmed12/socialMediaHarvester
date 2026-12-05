package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SchedulerWakeUps;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.MockResponse;

/**
 * A Handle's Schedule tab: every role reads it, Admins edit it. A schedule is UTC times plus one day rule; the clock
 * stands at 2026-01-01T00:00Z, a Thursday, and YouTube's Tracking Window is 14 days.
 */
@AppTest
class CollectionScheduleControllerTest {

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	SchedulerWakeUps scheduler;

	@Test
	void anAdminSetsCertainWeekdaysAndTheTabShowsTheNextRun() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		save(admin, handle, Map.of("times", List.of("17:00", "01:00"), "dayRule", "WEEKDAYS",
				"weekdays", List.of("MONDAY", "FRIDAY")))
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("01:00", "17:00"))
				.jsonPath("$.dayRule").isEqualTo("WEEKDAYS")
				.jsonPath("$.weekdays").isEqualTo(List.of("MONDAY", "FRIDAY"))
				.jsonPath("$.monthDays").value(nullValue())
				.jsonPath("$.nextRunAt").isEqualTo("2026-01-02T01:00:00Z")
				.jsonPath("$.gapLongerThanTrackingWindow").isEqualTo(false);

		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.weekdays").isEqualTo(List.of("MONDAY", "FRIDAY"))
				.jsonPath("$.trackingWindowDays").isEqualTo(14)
				.jsonPath("$.nextRunAt").isEqualTo("2026-01-02T01:00:00Z");
	}

	@Test
	void certainDaysOfTheMonthAndEveryNDaysFromAStartDate() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		save(admin, handle, Map.of("times", List.of("06:00"), "dayRule", "MONTH_DAYS", "monthDays", List.of(15, 1)))
				.expectBody()
				.jsonPath("$.monthDays").isEqualTo(List.of(1, 15))
				.jsonPath("$.nextRunAt").isEqualTo("2026-01-01T06:00:00Z");
		save(admin, handle, Map.of("times", List.of("06:00"), "dayRule", "EVERY_N_DAYS", "everyDays", 3,
				"startDate", "2026-01-05"))
				.expectBody()
				.jsonPath("$.everyDays").isEqualTo(3)
				.jsonPath("$.startDate").isEqualTo("2026-01-05")
				.jsonPath("$.monthDays").value(nullValue())
				.jsonPath("$.nextRunAt").isEqualTo("2026-01-05T06:00:00Z");
	}

	@Test
	void aScheduleWhoseGapIsLongerThanTheTrackingWindowIsSavedWithAWarning() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		save(admin, handle, Map.of("times", List.of("09:00"), "dayRule", "EVERY_N_DAYS", "everyDays", 30,
				"startDate", "2026-01-01"))
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.longestGapHours").isEqualTo(30 * 24)
				.jsonPath("$.gapLongerThanTrackingWindow").isEqualTo(true);
		admin.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectBody().jsonPath("$.everyDays").isEqualTo(30);
	}

	@Test
	void aScheduleMissingWhatItsDayRuleNeedsIsRefused() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		save(admin, handle, Map.of("times", List.of("09:00"), "dayRule", "WEEKDAYS"))
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("Pick at least one weekday");
		save(admin, handle, Map.of("times", List.of("25:00"), "dayRule", "EVERY_DAY"))
				.expectStatus().isBadRequest();
		save(admin, handle, Map.of("times", List.of(), "dayRule", "EVERY_DAY"))
				.expectStatus().isBadRequest();
		admin.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectBody().jsonPath("$.dayRule").isEqualTo("EVERY_DAY");
	}

	@Test
	void aRefusedScheduleSaysInTheAppsOwnWordsWhatItsDayRuleMisses() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		save(admin, handle, Map.of("times", List.of("09:00"), "dayRule", "MONTH_DAYS", "monthDays", List.of(0, 32)))
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("Pick days of the month from 1 to 31");
		save(admin, handle, Map.of("times", List.of("09:00"), "dayRule", "EVERY_N_DAYS", "everyDays", 367,
				"startDate", "2026-01-01"))
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("Every N days needs N from 1 to 366");
		save(admin, handle, Map.of("times", List.of("09:00"), "dayRule", "EVERY_N_DAYS", "everyDays", 7))
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("Every N days needs a start date");
	}

	@Test
	void onlyAdminsChangeASchedule() {
		long handle = nbaHandle(signedInAs(Role.ADMIN));

		save(signedInAs(Role.OPERATOR), handle, Map.of("times", List.of("10:00"), "dayRule", "EVERY_DAY"))
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
	}

	@Test
	void anAdminSetsTheHandlesOwnTrackingWindowWhichItsScheduledRunsRead() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		setTrackingWindow(admin, handle, Map.of("days", 3))
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.trackingWindowDays").isEqualTo(3)
				.jsonPath("$.gapLongerThanTrackingWindow").isEqualTo(false);
		clock.setInstant(Instant.parse("2026-01-01T09:00:00Z"));
		platformApi.enqueue(new MockResponse.Builder().code(400).body("{}").build());

		assertThat(scheduler.wakeUp()).singleElement()
				.satisfies(run -> assertThat(run.trackingWindowDays()).isEqualTo(3));
		admin.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectBody().jsonPath("$.trackingWindowDays").isEqualTo(3);
	}

	@Test
	void onlyAdminsChangeATrackingWindowAndOnlyToSomeDays() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = nbaHandle(admin);

		setTrackingWindow(signedInAs(Role.OPERATOR), handle, Map.of("days", 30))
				.expectStatus().isForbidden();
		setTrackingWindow(admin, handle, Map.of("days", 0)).expectStatus().isBadRequest();
		setTrackingWindow(admin, handle, Map.of()).expectStatus().isBadRequest();
		setTrackingWindow(admin, 999, Map.of("days", 30)).expectStatus().isNotFound();
	}

	@Test
	void theScheduleOfAHandleThatDoesNotExistIsNotFound() {
		WebTestClient admin = signedInAs(Role.ADMIN);

		admin.get().uri("/api/handles/{id}/schedule", 999).exchange().expectStatus().isNotFound();
		save(admin, 999, Map.of("times", List.of("10:00"), "dayRule", "EVERY_DAY")).expectStatus().isNotFound();
	}

	private static WebTestClient.ResponseSpec save(WebTestClient client, long handle, Map<String, ?> schedule) {
		return client.put().uri("/api/handles/{id}/schedule", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(schedule).exchange();
	}

	private static WebTestClient.ResponseSpec setTrackingWindow(WebTestClient client, long handle,
			Map<String, ?> request) {
		return client.put().uri("/api/handles/{id}/tracking-window", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(request).exchange();
	}

	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}

	private long nbaHandle(WebTestClient admin) {
		return HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
	}
}
