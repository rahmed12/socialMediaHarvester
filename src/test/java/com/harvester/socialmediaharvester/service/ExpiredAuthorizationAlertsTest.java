package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.RecordingMailSender;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * An Authorization that became Expired is a red alert, emailed to every Admin, with the countdown to the day it
 * becomes Revoked (YouTube: 21 days); the alert closes once it is reconnected or Revoked.
 */
@AppTest
class ExpiredAuthorizationAlertsTest {

	@Autowired
	AlertService alerts;

	@Autowired
	AuthorizationService authorizations;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	RecordingMailSender mail;

	@Autowired
	SignIn signIn;

	@Autowired
	TestClock clock;

	@Test
	void anExpiredAuthorizationIsAnAlertWithItsCountdownThatClosesWhenItIsRevoked() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long handle = youTubeHandle(admin);
		long authorization = authorizationRows.authorize(handle, "ya29.alert-test-access-token",
				"1//alert-test-refresh-token", TestClock.START.plus(Duration.ofHours(1)));
		authorizationRows.expire(authorization, TestClock.START);

		StepVerifier.create(alerts.check()).verifyComplete();

		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].kind").isEqualTo("EXPIRED_AUTHORIZATION")
				.jsonPath("$[0].state").isEqualTo("OPEN")
				.jsonPath("$[0].handleId").isEqualTo(handle)
				.jsonPath("$[0].message").isEqualTo("The Authorization of @NBA (YouTube) is Expired since "
						+ "2026-01-01: the owner's token stopped working. It becomes Revoked on 2026-01-22, in 21 "
						+ "days, unless the owner reconnects through a new Connect Link.");
		StepVerifier.create(alerts.check()).verifyComplete();
		assertThat(mail.sent()).as("an Expired Authorization is a red Alert, emailed once").hasSize(1);
		assertThat(mail.sent().getFirst().getTo()).containsExactly(signIn.firstAdminEmail());
		assertThat(mail.sent().getFirst().getText()).contains("@NBA (YouTube) is Expired");

		platformApi.enqueueRecorded("youtube/oauth-revoked.json");
		clock.advance(Duration.ofDays(21));
		StepVerifier.create(authorizations.revokeLongExpired()).expectNext(1L).verifyComplete();
		StepVerifier.create(alerts.check()).verifyComplete();

		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$[?(@.kind == 'EXPIRED_AUTHORIZATION')].state").isEqualTo("CLOSED");
	}

	private static long addBrand(WebTestClient admin, String name) {
		Map<?, ?> brand = admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) brand.get("id")).longValue();
	}

	private long youTubeHandle(WebTestClient admin) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", addBrand(admin, "NBA"))
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}
}
