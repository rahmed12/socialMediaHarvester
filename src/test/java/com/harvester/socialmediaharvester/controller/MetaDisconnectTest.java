package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.instagram.InstagramSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.MetaRateLimitRefusals;
import com.harvester.socialmediaharvester.support.MetaSignedRequests;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.RecordedRequest;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Disconnecting a Meta Authorization revokes it without asking Meta and keeps its token sealed (ADR 0005).
 * So an Admin can turn it back on while Meta accepts the token; a Data Deletion Request still wipes it.
 */
@AppTest
class MetaDisconnectTest {

	/** The Meta user {@link AuthorizationRows#authorize} records as who granted an Authorization. */
	private static final String OWNER = "110248495921238986420";
	private static final String PAGE_TOKEN = "owner-page-token-for-meta-disconnect-test";

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	InstagramSettings instagram;

	@Autowired
	TestClock clock;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	private WebTestClient admin;

	@Test
	void aMetaDisconnectRevokesButKeepsTheTokenSealedAndAsksMetaNothing() {
		long handle = nbaInstagramHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		clock.advance(Duration.ofHours(2));

		disconnect(authorization).expectStatus().isNoContent();

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("REVOKED")
				.jsonPath("$[0].revokedAt").isEqualTo("2026-01-01T02:00:00Z")
				.jsonPath("$[0].canTurnBackOn").isEqualTo(true);
		StepVerifier.create(tokenKept(handle))
				.assertNext(kept -> assertThat(kept).as("the Revoked Authorization keeps its token").isTrue())
				.verifyComplete();
		assertThat(platformApi.requestsReceived()).as("Meta is asked nothing").isZero();
	}

	@Test
	void anAdminTurnsARevokedMetaAuthorizationBackOnWhenMetaStillAcceptsItsToken() throws InterruptedException {
		long handle = nbaInstagramHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		disconnect(authorization).expectStatus().isNoContent();
		platformApi.enqueueRecorded("facebook/page.json");

		turnBackOn(authorization).expectStatus().isNoContent();

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].endedAt").doesNotExist()
				.jsonPath("$[0].revokedAt").doesNotExist()
				.jsonPath("$[0].canTurnBackOn").isEqualTo(false);
		StepVerifier.create(authorizationRows.activeAccessTokenIs(handle, PAGE_TOKEN))
				.assertNext(same -> assertThat(same).as("the kept token is the Active one's").isTrue())
				.verifyComplete();
		RecordedRequest check = platformApi.takeRequest();
		assertThat(check.getUrl().encodedPath()).endsWith("/me");
		assertThat(("Bearer " + PAGE_TOKEN).equals(check.getHeaders().get("Authorization")))
				.as("the kept token is checked in the header").isTrue();
		assertThat(check.getUrl().toString().contains(PAGE_TOKEN)).as("the token is in the URL").isFalse();
		assertThat(platformApi.requestsReceived()).as("one cheap call").isEqualTo(1);
	}

	@Test
	void aFacebookDisconnectKeepsTheTokenToo() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		long handle = addHandle(addBrand(admin, "Harvester"), "facebook", "@harvestertestpage");
		platformApi.reset();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);

		disconnect(authorization).expectStatus().isNoContent();

		StepVerifier.create(tokenKept(handle))
				.assertNext(kept -> assertThat(kept).isTrue())
				.verifyComplete();
		assertThat(platformApi.requestsReceived()).isZero();
	}

	@Test
	void aTokenMetaNoLongerAcceptsIsNotTurnedBackOnAndPointsToReconnect() {
		long handle = nbaInstagramHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		disconnect(authorization).expectStatus().isNoContent();
		platformApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());

		String detail = (String) turnBackOn(authorization).expectStatus().isEqualTo(409)
				.expectBody(Map.class).returnResult().getResponseBody().get("detail");

		assertThat(detail).isEqualTo("Meta no longer accepts this Authorization's token. Reconnect the Handle "
				+ "through a new Connect Link.");
		assertThat(detail.contains(PAGE_TOKEN)).isFalse();
		StepVerifier.create(stateOf(handle))
				.assertNext(state -> assertThat(state).isEqualTo("REVOKED"))
				.verifyComplete();
	}

	@Test
	void aCheckMetaRefusesForItsRateLimitSaysTheRateLimitIsUsedUpAndLeavesTheAuthorizationRevoked() {
		long handle = nbaInstagramHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		disconnect(authorization).expectStatus().isNoContent();
		MetaRateLimitRefusals.enqueue(platformApi, MetaRateLimitRefusals.APPLICATION_REQUEST_LIMIT);

		turnBackOn(authorization).expectStatus().isEqualTo(503)
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Instagram's Rate Limit is used up; try again after it resets");

		StepVerifier.create(stateOf(handle))
				.assertNext(state -> assertThat(state).isEqualTo("REVOKED"))
				.verifyComplete();
		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn("instagram"), CollectionRunKind.MANUAL))
				.as("Instagram's Collection Runs pause").expectNext(false).verifyComplete();
	}

	@Test
	void anAuthorizationWhoseHandleWasReconnectedIsNotTurnedBackOn() {
		long handle = nbaInstagramHandle();
		long revoked = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		disconnect(revoked).expectStatus().isNoContent();
		authorizationRows.authorize(handle, "a-newer-page-token", null, null);

		turnBackOn(revoked).expectStatus().isEqualTo(409)
				.expectBody().jsonPath("$.detail").isEqualTo("The Handle already has a newer Authorization.");
		assertThat(platformApi.requestsReceived()).as("Meta is asked nothing").isZero();
	}

	@Test
	void onlyARevokedAuthorizationThatKeptItsTokenIsTurnedBackOn() {
		long handle = nbaInstagramHandle();
		long active = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);

		turnBackOn(active).expectStatus().isEqualTo(409)
				.expectBody().jsonPath("$.detail").isEqualTo("Only a Revoked Instagram or Facebook Authorization "
						+ "that kept its token can be turned back on. Reconnect the Handle through a new "
						+ "Connect Link.");
		turnBackOn(active + 1000).expectStatus().isNotFound();
		WebTestClient operator = signIn.asA(Role.OPERATOR).mutateWith(csrf());
		operator.post().uri("/api/authorizations/{id}/reactivation", active).exchange()
				.expectStatus().isForbidden();
	}

	@Test
	void aYouTubeDisconnectStillWipesTheTokenSoItCannotBeTurnedBackOn() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long handle = HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		long authorization = authorizationRows.authorize(handle, "youtube-access", "youtube-refresh",
				TestClock.START.plusSeconds(3600));
		platformApi.reset();
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");
		disconnect(authorization).expectStatus().isNoContent();

		StepVerifier.create(tokenKept(handle))
				.assertNext(kept -> assertThat(kept).as("YouTube's tokens are wiped").isFalse())
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody().jsonPath("$[0].canTurnBackOn").isEqualTo(false);
		turnBackOn(authorization).expectStatus().isEqualTo(409);
	}

	@Test
	void aDataDeletionRequestWipesTheTokenADisconnectKept() {
		long handle = nbaInstagramHandle();
		long authorization = authorizationRows.authorize(handle, PAGE_TOKEN, null, null);
		disconnect(authorization).expectStatus().isNoContent();
		clock.advance(Duration.ofHours(1));

		client.post().uri("/api/meta/data-deletion")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(BodyInserters.fromFormData("signed_request",
						MetaSignedRequests.aboutUser(OWNER, instagram.appSecret().reveal())))
				.exchange()
				.expectStatus().isOk();

		StepVerifier.create(tokenKept(handle))
				.assertNext(kept -> assertThat(kept).as("the kept token is wiped").isFalse())
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("REVOKED")
				.jsonPath("$[0].revokedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[0].canTurnBackOn").isEqualTo(false);
	}

	private WebTestClient.ResponseSpec disconnect(long authorization) {
		return admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange();
	}

	private WebTestClient.ResponseSpec turnBackOn(long authorization) {
		return admin.post().uri("/api/authorizations/{id}/reactivation", authorization).exchange();
	}

	private Mono<String> stateOf(long handle) {
		return authorizationRows.tokensOfHandle(handle).map(stored -> stored.getFirst().state());
	}

	/** Whether the Handle's first Authorization still holds a token; a boolean, so no token is printed. */
	private Mono<Boolean> tokenKept(long handle) {
		return authorizationRows.tokensOfHandle(handle).map(List::getFirst)
				.map(tokens -> tokens.accessToken() != null);
	}

	private long nbaInstagramHandle() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		platformApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");
		long handle = addHandle(addBrand(admin, "NBA"), "instagram", "@nba");
		platformApi.reset();
		return handle;
	}

	private long addHandle(long brand, String platform, String name) {
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", brand)
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", platform, "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) added.get("id")).longValue();
	}
}
