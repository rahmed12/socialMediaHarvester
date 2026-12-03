package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.PurgeRun;
import com.harvester.socialmediaharvester.model.PurgeRunStatus;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.UserAccount;
import com.harvester.socialmediaharvester.repository.PurgeRunRepository;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.RecordingMailSender;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * Purge alerts (#43): a daily purge that failed or didn't run is an alert and an email to every Admin. The purge is
 * due daily at 03:00 UTC; the clock starts at 2026-01-01T00:00Z, so the latest due time is 2025-12-31T03:00Z.
 */
@AppTest
class PurgeAlertsTest {

	private static final Instant YESTERDAY_DUE = Instant.parse("2025-12-31T03:00:00Z");
	private static final Instant TODAY_DUE = Instant.parse("2026-01-01T03:00:00Z");

	@Autowired
	AlertService alerts;

	@Autowired
	PurgeService purges;

	@Autowired
	PurgeRunRepository purgeRuns;

	@Autowired
	UserAccountService accounts;

	@Autowired
	RecordingMailSender mail;

	@Autowired
	FirstAdminProperties firstAdmin;

	@Autowired
	SignIn signIn;

	@Autowired
	TestClock clock;

	@Test
	void aFailedPurgeIsAnAlertEmailedOnceToEveryAdminAndClosesWhenAPurgeSucceeds() {
		accounts.create("second.admin@harvester.test", "second-admin-password", Role.ADMIN).block();
		UserAccount gone = accounts.create("gone.admin@harvester.test", "gone-admin-password", Role.ADMIN).block();
		accounts.disable(gone.id()).block();
		accounts.create("operator@harvester.test", "operator-password", Role.OPERATOR).block();
		failedPurge(YESTERDAY_DUE);

		alerts.check().block();
		alerts.check().block();

		WebTestClient admin = signIn.asA(Role.ADMIN);
		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("PURGE_FAILED")
				.jsonPath("$[0].state").isEqualTo("OPEN")
				.jsonPath("$[0].handleId").doesNotExist()
				.jsonPath("$[0].message").value(message ->
						assertThat((String) message).contains("2025-12-31T03:00:00Z", "IllegalStateException"));
		List<SimpleMailMessage> sent = mail.sent();
		assertThat(sent).hasSize(1);
		assertThat(sent.getFirst().getTo())
				.containsExactlyInAnyOrder(firstAdmin.email(), "second.admin@harvester.test");
		assertThat(sent.getFirst().getFrom()).isEqualTo("harvester@harvester.test");
		assertThat(sent.getFirst().getSubject()).contains("purge");
		assertThat(sent.getFirst().getText()).contains("2025-12-31T03:00:00Z");

		clock.setInstant(TODAY_DUE.plusSeconds(60));
		assertThat(purges.runIfDue().block().status()).isEqualTo(PurgeRunStatus.SUCCEEDED);
		alerts.check().block();

		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("CLOSED")
				.jsonPath("$[0].closedAt").isEqualTo("2026-01-01T03:01:00Z");
		assertThat(mail.sent()).hasSize(1);
	}

	@Test
	void aPurgeMissedWhileTheAppWasDownIsAlertedAndEmailedEvenThoughTheNextPurgeSucceeded() {
		purges.runIfDue().block();
		clock.setInstant(Instant.parse("2026-01-02T05:00:00Z"));
		purges.runIfDue().block();

		alerts.check().block();

		WebTestClient admin = signIn.asA(Role.ADMIN);
		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("PURGE_MISSED")
				.jsonPath("$[0].message").value(message ->
						assertThat((String) message).contains("2026-01-01T03:00:00Z"));
		assertThat(mail.sent()).hasSize(1);

		clock.setInstant(Instant.parse("2026-01-02T05:01:00Z"));
		alerts.check().block();
		alerts.check().block();

		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("CLOSED");
		assertThat(mail.sent()).hasSize(1);
	}

	@Test
	void aPurgeThatHasNotStartedAnHourAfterItsDueTimeIsMissed() {
		purges.runIfDue().block();

		clock.setInstant(TODAY_DUE.plusSeconds(59 * 60));
		alerts.check().block();
		assertThat(alerts.shown().collectList().block()).isEmpty();

		clock.setInstant(TODAY_DUE.plusSeconds(61 * 60));
		alerts.check().block();

		WebTestClient admin = signIn.asA(Role.ADMIN);
		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("PURGE_MISSED")
				.jsonPath("$[0].message").value(message ->
						assertThat((String) message).contains("2026-01-01T03:00:00Z"));
		assertThat(mail.sent()).hasSize(1);

		purges.runIfDue().block();
		alerts.check().block();
		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("CLOSED");
	}

	@Test
	void anEmailTheMailServerRefusedIsSentAtTheNextCheck() {
		failedPurge(YESTERDAY_DUE);
		mail.refuseEmails(true);

		alerts.check().block();
		assertThat(mail.sent()).isEmpty();

		mail.refuseEmails(false);
		alerts.check().block();
		assertThat(mail.sent()).hasSize(1);
	}

	private void failedPurge(Instant due) {
		PurgeRun started = purgeRuns.start(due, due).block();
		purgeRuns.end(started.id(), PurgeRunStatus.FAILED, due.plusSeconds(5), "IllegalStateException").block();
	}
}
