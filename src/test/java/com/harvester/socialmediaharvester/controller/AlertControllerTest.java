package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.repository.AlertRepository;
import com.harvester.socialmediaharvester.service.AlertService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.HandleRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.RecordingMailSender;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * The Alerts screen (#43). The test profile switches the alert timer off: tests move the {@link TestClock} and call
 * {@link AlertService#check()} themselves. The clock starts at 2026-01-01T00:00Z.
 */
@AppTest
class AlertControllerTest {

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	HandleRows handleRows;

	@Autowired
	AlertService alerts;

	@Autowired
	TestClock clock;

	@Autowired
	RecordingMailSender mail;

	@Autowired
	AlertRepository alertRows;

	@Test
	void aStoppedHandleRaisesARedAlertThatClosesOnceTheHandleIsRestarted() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		handleRows.markStopped(handle).block();

		alerts.check().block();

		WebTestClient operator = signedInAs(Role.OPERATOR);
		operator.get().uri("/api/alerts").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("STOPPED_HANDLE")
				.jsonPath("$[0].state").isEqualTo("OPEN")
				.jsonPath("$[0].level").isEqualTo("RED")
				.jsonPath("$[0].handleId").isEqualTo(handle)
				.jsonPath("$[0].handleName").isEqualTo("@NBA")
				.jsonPath("$[0].raisedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[0].message").isNotEmpty();

		alerts.check().block();
		operator.get().uri("/api/alerts").exchange().expectBody().jsonPath("$.length()").isEqualTo(1);
		assertThat(mail.sent()).as("a Stopped Handle is a red Alert, emailed once").hasSize(1);
		assertThat(mail.sent().getFirst().getTo()).containsExactly(signIn.firstAdminEmail());
		assertThat(mail.sent().getFirst().getSubject())
				.isEqualTo("Social Media Harvester red alert: a Handle was stopped");
		assertThat(mail.sent().getFirst().getText()).contains("@NBA");

		operator.post().uri("/api/handles/{id}/restart", handle).exchange().expectStatus().isOk();
		clock.advance(Duration.ofMinutes(5));
		alerts.check().block();

		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("CLOSED")
				.jsonPath("$[0].closedAt").isEqualTo("2026-01-01T00:05:00Z");
	}

	@Test
	void aStoppedHandleAlertRaisedBeforeRedAlertsWereEmailedGetsItsOneEmailAtTheNextCheck() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		handleRows.markStopped(handle).block();
		alertRows.raise(AlertProblem.ofHandle(AlertKind.STOPPED_HANDLE, handle, "@NBA was stopped"),
				TestClock.START.minus(Duration.ofDays(3))).block();

		alerts.check().block();
		alerts.check().block();

		assertThat(mail.sent()).hasSize(1);
		assertThat(mail.sent().getFirst().getText()).contains("@NBA was stopped");
	}

	@Test
	void redAlertsAreListedBeforeYellowOnesAndNewestFirstWithinALevel() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		alertRows.raise(new AlertProblem(AlertKind.PURGE_FAILED, "purge:old", null, "older red"),
				TestClock.START.minus(Duration.ofHours(3))).block();
		alertRows.raise(AlertProblem.ofHandle(AlertKind.FAILED_RUN, handle, "newer yellow"),
				TestClock.START.minus(Duration.ofHours(2))).block();
		alertRows.raise(AlertProblem.ofHandle(AlertKind.STOPPED_HANDLE, handle, "newest red"),
				TestClock.START.minus(Duration.ofHours(1))).block();

		signedInAs(Role.OPERATOR).get().uri("/api/alerts").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[*].message").isEqualTo(List.of("newest red", "older red", "newer yellow"));
	}

	@Test
	void aFailedRunRaisesAYellowAlertThatClosesWhenALaterRunCompletes() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		handleRows.recordEndedRun(handle, CollectionRunStatus.COMPLETED, Instant.parse("2025-12-31T09:00:00Z"))
				.block();
		long failed = handleRows.recordEndedRun(handle, CollectionRunStatus.FAILED,
				Instant.parse("2026-01-01T09:00:00Z")).block();
		clock.setInstant(Instant.parse("2026-01-01T09:01:00Z"));

		alerts.check().block();

		WebTestClient operator = signedInAs(Role.OPERATOR);
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("FAILED_RUN")
				.jsonPath("$[0].state").isEqualTo("OPEN")
				.jsonPath("$[0].level").isEqualTo("YELLOW")
				.jsonPath("$[0].handleName").isEqualTo("@NBA")
				.jsonPath("$[0].message").value(message -> assertThat((String) message).contains("#" + failed));
		assertThat(mail.sent()).as("a failed Collection Run is a yellow Alert").isEmpty();

		handleRows.recordEndedRun(handle, CollectionRunStatus.PARTIAL, Instant.parse("2026-01-01T10:00:00Z"))
				.block();
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange().expectBody().jsonPath("$[0].state").isEqualTo("OPEN");

		handleRows.recordEndedRun(handle, CollectionRunStatus.COMPLETED, Instant.parse("2026-01-01T11:00:00Z"))
				.block();
		clock.setInstant(Instant.parse("2026-01-01T11:01:00Z"));
		alerts.check().block();

		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("FAILED_RUN")
				.jsonPath("$[0].state").isEqualTo("CLOSED")
				.jsonPath("$[0].closedAt").isEqualTo("2026-01-01T11:01:00Z");
	}

	@Test
	void aHandleWithNoCompletedRunForTwiceTheLongestGapOfItsScheduleIsStale() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		WebTestClient operator = signedInAs(Role.OPERATOR);

		clock.setInstant(Instant.parse("2026-01-02T23:59:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);

		clock.setInstant(Instant.parse("2026-01-03T00:01:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("STALE_HANDLE")
				.jsonPath("$[0].handleId").isEqualTo(handle)
				.jsonPath("$[0].state").isEqualTo("OPEN");
		assertThat(mail.sent()).as("a stale Handle is a yellow Alert").isEmpty();

		handleRows.recordEndedRun(handle, CollectionRunStatus.COMPLETED, Instant.parse("2026-01-03T00:30:00Z"))
				.block();
		clock.setInstant(Instant.parse("2026-01-03T00:31:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("CLOSED");
	}

	@Test
	void anOperatorAcknowledgesAnOpenAlertWhichStillClosesOnItsOwnAndShowsTheirUsername() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		handleRows.markStopped(handle).block();
		alerts.check().block();
		WebTestClient operator = signedInAs(Role.OPERATOR);
		long alert = idOfFirstAlert(operator);
		clock.advance(Duration.ofMinutes(2));

		operator.post().uri("/api/alerts/{id}/acknowledgement", alert).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.state").isEqualTo("ACKNOWLEDGED")
				.jsonPath("$.acknowledgedAt").isEqualTo("2026-01-01T00:02:00Z")
				.jsonPath("$.acknowledgedBy").isEqualTo("operator.member");
		admin.post().uri("/api/alerts/{id}/acknowledgement", alert).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.acknowledgedBy").isEqualTo("operator.member");

		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("ACKNOWLEDGED");

		operator.post().uri("/api/handles/{id}/restart", handle).exchange().expectStatus().isOk();
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("CLOSED")
				.jsonPath("$[0].acknowledgedBy").isEqualTo("operator.member");
		assertThat(operator.get().uri("/api/alerts").exchange()
				.expectBody(String.class).returnResult().getResponseBody())
				.as("no email in the alerts").doesNotContain("@harvester.test");

		operator.post().uri("/api/alerts/{id}/acknowledgement", alert).exchange()
				.expectStatus().isEqualTo(409)
				.expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
		operator.post().uri("/api/alerts/{id}/acknowledgement", alert + 100).exchange()
				.expectStatus().isNotFound()
				.expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	void anAlertShowsTheNewUsernameOfWhoeverAcknowledgedItAfterAnAdminRenamesThem() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		handleRows.markStopped(handle).block();
		alerts.check().block();
		WebTestClient operator = signedInAs(Role.OPERATOR);
		long alert = idOfFirstAlert(operator);
		operator.post().uri("/api/alerts/{id}/acknowledgement", alert).exchange().expectStatus().isOk();
		long operatorId = idOfUser(admin, "operator.member");

		admin.put().uri("/api/users/{id}/username", operatorId).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("username", "night.shift")).exchange()
				.expectStatus().isOk();

		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$[0].id").isEqualTo(alert)
				.jsonPath("$[0].acknowledgedBy").isEqualTo("night.shift");
	}

	@Test
	void viewersDontSeeAlerts() {
		WebTestClient viewer = signedInAs(Role.VIEWER);

		viewer.get().uri("/api/alerts").exchange().expectStatus().isForbidden();
		viewer.post().uri("/api/alerts/{id}/acknowledgement", 1).exchange().expectStatus().isForbidden();
		// The page itself is the frontend for everyone; it tells a Viewer the page is not available to their role.
		viewer.get().uri("/alerts").accept(MediaType.TEXT_HTML).exchange().expectStatus().isOk();
	}

	private static long idOfUser(WebTestClient admin, String username) {
		List<Map<String, Object>> users = admin.get().uri("/api/users").exchange()
				.expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				}).returnResult().getResponseBody();
		Object id = users.stream()
				.filter(user -> username.equals(user.get("username")))
				.map(user -> user.get("id"))
				.findFirst().orElseThrow();
		return ((Number) id).longValue();
	}

	private static long idOfFirstAlert(WebTestClient client) {
		Object id = client.get().uri("/api/alerts").exchange()
				.expectBody(List.class).returnResult().getResponseBody().stream()
				.map(alert -> ((Map<?, ?>) alert).get("id"))
				.findFirst().orElseThrow();
		return ((Number) id).longValue();
	}

	/** See SlotStaggeringTest: each 10-minute YouTube slot owns 62.5 units of scheduled runs. */
	@Test
	void aHandlePushedToALaterSlotIsRateLimitPressureUntilItsScheduleDropsThatTime() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long nba = youTubeHandle(admin, brand, "@NBA", "UCnba");
		long nbaTv = youTubeHandle(admin, brand, "@NBATV", "UCnbatv");
		handleRows.recordCompletedRun(nba, 40, Instant.parse("2025-12-31T09:00:00Z")).block();
		handleRows.recordCompletedRun(nbaTv, 30, Instant.parse("2025-12-31T09:00:00Z")).block();
		saveSchedule(admin, nbaTv, List.of("09:05", "15:00"))
				.expectBody().jsonPath("$.pushedTimes[0].assigned").isEqualTo("09:10");

		alerts.check().block();

		WebTestClient operator = signedInAs(Role.OPERATOR);
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("RATE_LIMIT_PRESSURE")
				.jsonPath("$[0].handleId").isEqualTo(nbaTv)
				.jsonPath("$[0].message").value(message -> assertThat((String) message).contains("09:05", "09:10"));
		assertThat(mail.sent()).as("Rate Limit pressure is a yellow Alert").isEmpty();

		saveSchedule(admin, nbaTv, List.of("15:00")).expectStatus().isOk();
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("CLOSED");
	}

	@Test
	void aPushedTimeIsRateLimitPressureOnlyUntilARunCompletesAtThatTime() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long nba = youTubeHandle(admin, brand, "@NBA", "UCnba");
		long nbaTv = youTubeHandle(admin, brand, "@NBATV", "UCnbatv");
		handleRows.recordCompletedRun(nba, 40, Instant.parse("2025-12-31T09:00:00Z")).block();
		handleRows.recordCompletedRun(nbaTv, 30, Instant.parse("2025-12-31T09:00:00Z")).block();
		saveSchedule(admin, nbaTv, List.of("09:05", "15:00"))
				.expectBody().jsonPath("$.pushedTimes[0].assigned").isEqualTo("09:10");
		WebTestClient operator = signedInAs(Role.OPERATOR);

		handleRows.recordCompletedRun(nbaTv, 30, Instant.parse("2026-01-01T09:00:00Z")).block();
		clock.setInstant(Instant.parse("2026-01-01T09:01:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("RATE_LIMIT_PRESSURE")
				.jsonPath("$[0].state").isEqualTo("OPEN");

		handleRows.recordCompletedRun(nbaTv, 30, Instant.parse("2026-01-01T09:15:00Z")).block();
		clock.setInstant(Instant.parse("2026-01-01T09:16:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("CLOSED");
	}

	@Test
	void aPartialRunNotCompletedByTheNextScheduledTimeIsRateLimitPressure() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long handle = youTubeHandle(admin, addBrand(admin, "NBA"), "@NBA", "UCnba");
		long partial = handleRows.recordEndedRun(handle, CollectionRunStatus.PARTIAL,
				Instant.parse("2026-01-01T09:30:00Z")).block();
		WebTestClient operator = signedInAs(Role.OPERATOR);

		clock.setInstant(Instant.parse("2026-01-02T08:59:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);

		clock.setInstant(Instant.parse("2026-01-02T09:01:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("RATE_LIMIT_PRESSURE")
				.jsonPath("$[0].message").value(message -> assertThat((String) message).contains("#" + partial));

		handleRows.recordEndedRun(handle, CollectionRunStatus.COMPLETED, Instant.parse("2026-01-02T09:30:00Z"))
				.block();
		clock.setInstant(Instant.parse("2026-01-02T09:31:00Z"));
		alerts.check().block();
		operator.get().uri("/api/alerts").exchange().expectBody().jsonPath("$[0].state").isEqualTo("CLOSED");
	}

	private static WebTestClient.ResponseSpec saveSchedule(WebTestClient client, long handle, List<String> times) {
		return client.put().uri("/api/handles/{id}/schedule", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("times", times, "dayRule", "EVERY_DAY")).exchange();
	}

	private long youTubeHandle(WebTestClient admin, long brand, String name, String channelId) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json",
				answer -> answer.replace("UCWJ2lWNubArHWmf3FIHbfcQ", channelId));
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}

	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}
}
