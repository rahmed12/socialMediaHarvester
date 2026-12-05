package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.service.AuthorizationService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/**
 * How Authorizations end (ADR 0005): an Admin disconnects one, removing a Handle revokes its Authorization, and an
 * Expired one becomes Revoked after its Platform's set number of days (YouTube 21). Revoked means tokens wiped
 * and revoked at the Platform.
 */
@AppTest
class AuthorizationLifecycleTest {

	private static final String ACCESS_TOKEN = "ya29.owner-access-token-for-lifecycle-test";
	private static final String REFRESH_TOKEN = "1//owner-refresh-token-for-lifecycle-test";
	private static final Instant EXPIRED_AT = TestClock.START;
	private static final Duration YOUTUBE_EXPIRED_TO_REVOKED = Duration.ofDays(21);

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	AuthorizationService authorizations;

	@Autowired
	TestClock clock;

	private WebTestClient admin;

	@Test
	void anAdminDisconnectsAnAuthorizationWhichIsRevokedWipedAndRevokedAtThePlatform() throws InterruptedException {
		long handle = nbaHandle();
		long authorization = authorize(handle);
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");
		clock.advance(Duration.ofHours(2));

		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().isNoContent();

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("REVOKED")
				.jsonPath("$[0].endedAt").isEqualTo("2026-01-01T02:00:00Z")
				.jsonPath("$[0].revokedAt").isEqualTo("2026-01-01T02:00:00Z");
		assertTokensWiped(handle);
		assertRevokedAtGoogle();
		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody()
				.jsonPath("$.authorized").isEqualTo(false)
				.jsonPath("$.authorization").isEqualTo("REVOKED");
	}

	@Test
	void aDisconnectIsRevokedEvenWhenThePlatformCannotBeAsked() {
		long handle = nbaHandle();
		long authorization = authorize(handle);
		platformApi.enqueue(new MockResponse.Builder().code(503).build());

		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().isNoContent();

		assertTokensWiped(handle);
	}

	@Test
	void anEndedAuthorizationCannotBeDisconnectedAgain() {
		long handle = nbaHandle();
		long authorization = authorize(handle);
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");
		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().isNoContent();

		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().isEqualTo(409)
				.expectBody().jsonPath("$.detail").isEqualTo("This Authorization has already ended.");
		admin.post().uri("/api/authorizations/{id}/disconnection", authorization + 1000).exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void onlyAdminsDisconnectOrListAuthorizationsAndConnectLinks() {
		long handle = nbaHandle();
		long authorization = authorize(handle);
		WebTestClient operator = signIn.asA(Role.OPERATOR).mutateWith(csrf());

		operator.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().isForbidden();
		operator.get().uri("/api/authorizations").exchange().expectStatus().isForbidden();
		operator.get().uri("/api/connect-links").exchange().expectStatus().isForbidden();
	}

	@Test
	void removingAHandleRevokesItsAuthorization() throws InterruptedException {
		long handle = nbaHandle();
		authorize(handle);
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");

		admin.delete().uri("/api/handles/{id}", handle).exchange().expectStatus().isNoContent();

		admin.get().uri("/api/authorizations").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].handleId").isEqualTo(handle)
				.jsonPath("$[0].state").isEqualTo("REVOKED");
		assertTokensWiped(handle);
		assertRevokedAtGoogle();
	}

	@Test
	void removingABrandRevokesTheAuthorizationsOfItsHandles() throws InterruptedException {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long brand = addBrand(admin, "NBA");
		long handle = HandleControllerTest.addYouTubeHandle(admin, platformApi, brand, "@NBA");
		platformApi.takeRequest();
		authorize(handle);
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");

		admin.delete().uri("/api/brands/{id}", brand).exchange().expectStatus().isNoContent();

		admin.get().uri("/api/authorizations").exchange()
				.expectBody()
				.jsonPath("$[0].handleId").isEqualTo(handle)
				.jsonPath("$[0].state").isEqualTo("REVOKED");
		assertTokensWiped(handle);
		assertRevokedAtGoogle();
	}

	@Test
	void anExpiredAuthorizationShowsItsCountdownAndBecomesRevokedAfterThePlatformsDays()
			throws InterruptedException {
		long handle = nbaHandle();
		long authorization = authorize(handle);
		authorizationRows.expire(authorization, EXPIRED_AT);

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("EXPIRED")
				.jsonPath("$[0].revokesAt").isEqualTo("2026-01-22T00:00:00Z");
		admin.get().uri("/api/handles").exchange()
				.expectBody().jsonPath("$[0].authorization").isEqualTo("NEEDS_RECONNECT");

		clock.advance(YOUTUBE_EXPIRED_TO_REVOKED.minusMinutes(1));
		StepVerifier.create(authorizations.revokeLongExpired()).expectNext(0L).verifyComplete();
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");
		clock.advance(Duration.ofMinutes(1));
		StepVerifier.create(authorizations.revokeLongExpired()).expectNext(1L).verifyComplete();

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("REVOKED")
				.jsonPath("$[0].endedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[0].revokedAt").isEqualTo("2026-01-22T00:00:00Z")
				.jsonPath("$[0].revokesAt").doesNotExist();
		assertTokensWiped(handle);
		assertRevokedAtGoogle();
	}

	@Test
	void theAuthorizationsScreenListsEveryAuthorizationWithItsHandleAndBrand() {
		long handle = nbaHandle();
		authorize(handle);

		admin.get().uri("/api/authorizations").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].handleId").isEqualTo(handle)
				.jsonPath("$[0].handleName").isEqualTo("@NBA")
				.jsonPath("$[0].brandName").isEqualTo("NBA")
				.jsonPath("$[0].platformName").isEqualTo("YouTube")
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedByName").isEqualTo("Jane Owner");
		admin.get().uri("/api/handles").exchange()
				.expectBody().jsonPath("$[0].authorization").isEqualTo("AUTHORIZED");
	}

	@Test
	void theAuthorizationsScreenListsEveryConnectLink() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long nba = addBrand(admin, "NBA");
		long wnba = addBrand(admin, "WNBA");
		ConnectLinkControllerTest.createLinkBody(admin, nba);
		clock.advance(Duration.ofMinutes(1));
		ConnectLinkControllerTest.createLinkBody(admin, wnba);

		admin.get().uri("/api/connect-links").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].brandId").isEqualTo(wnba)
				.jsonPath("$[0].brandName").isEqualTo("WNBA")
				.jsonPath("$[1].brandName").isEqualTo("NBA")
				.jsonPath("$[1].state").isEqualTo("USABLE");
	}

	@Test
	void aHandleWithoutAuthorizationsHasNoAuthorizationBadge() {
		long handle = nbaHandle();

		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.authorization").doesNotExist();
	}

	private long authorize(long handle) {
		return authorizationRows.authorize(handle, ACCESS_TOKEN, REFRESH_TOKEN,
				TestClock.START.plus(Duration.ofHours(1)));
	}

	private void assertTokensWiped(long handle) {
		StepVerifier.create(authorizationRows.tokensOfHandle(handle))
				.assertNext(stored -> {
					assertThat(stored).hasSize(1);
					assertThat(stored.getFirst().state()).isEqualTo("REVOKED");
					assertThat(stored.getFirst().accessToken() == null && stored.getFirst().refreshToken() == null)
							.as("the Revoked Authorization's tokens are wiped").isTrue();
				})
				.verifyComplete();
	}

	private void assertRevokedAtGoogle() throws InterruptedException {
		RecordedRequest revoke = platformApi.takeRequest();
		assertThat(revoke.getUrl().encodedPath()).isEqualTo("/google/revoke");
		assertThat(revoke.getBody().utf8().contains("token=" + REFRESH_TOKEN.replace("/", "%2F")))
				.as("the refresh token is revoked at Google").isTrue();
	}

	private long nbaHandle() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long handle = HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		try {
			platformApi.takeRequest();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
		return handle;
	}
}
