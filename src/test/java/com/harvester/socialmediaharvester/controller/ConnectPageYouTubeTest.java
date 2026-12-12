package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.ConnectLinkControllerTest.linkPath;
import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static com.harvester.socialmediaharvester.support.ConnectedHandles.authorizationIdsOfHandle;
import static com.harvester.socialmediaharvester.support.ConnectedHandles.onlyHandleId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.security.TokenEncryptor;
import com.harvester.socialmediaharvester.service.AlertService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.OwnerBrowser;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * An account owner connects YouTube (Google's login stubbed) and picks channels;
 * each pick becomes an Authorization the team then sees on the Handle.
 */
@AppTest
class ConnectPageYouTubeTest {

	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String ACCESS_TOKEN = "ya29.fixture-owner-access-token";
	private static final String REFRESH_TOKEN = "1//fixture-owner-refresh-token";

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	TokenEncryptor encryptor;

	@Autowired
	AlertService alerts;

	@Test
	void eachPickedChannelBecomesAnActiveAuthorizationAndUnpickedOnesStoreNothing() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, brand));
		owner.startYouTube();
		clock.advance(Duration.ofMinutes(5));

		String pick = owner.comeBackFromGoogle();
		assertThat(pick).contains("@nba").contains("@nbahistory").contains("Jane Owner");

		owner.pick(NBA_CHANNEL)
				.jsonPath("$.platformName").isEqualTo("YouTube")
				.jsonPath("$.connected").isEqualTo(List.of("@nba"))
				.jsonPath("$.linkToken").doesNotExist();
		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].name").isEqualTo("@nba")
				.jsonPath("$[0].platformAccountId").isEqualTo(NBA_CHANNEL)
				.jsonPath("$[0].brandId").isEqualTo(brand)
				.jsonPath("$[0].authorized").isEqualTo(true);
		admin.get().uri("/api/handles/{id}/authorizations", onlyHandleId(admin)).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedByUserId").isEqualTo("110248495921238986420")
				.jsonPath("$[0].grantedByName").isEqualTo("Jane Owner")
				.jsonPath("$[0].grantedAt").isEqualTo("2026-01-01T00:05:00Z")
				.jsonPath("$[0].keptUnderAnotherBrand").isEqualTo(false);
		admin.get().uri("/api/brands").exchange()
				.expectBody().jsonPath("$[0].platforms[0].authorized").isEqualTo(1);
	}

	@Test
	void tokensAreStoredAesGcmEncrypted() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();
		owner.pick(NBA_CHANNEL);

		StepVerifier.create(authorizationRows.tokensOfHandle(onlyHandleId(admin)).map(List::getFirst))
				.assertNext(stored -> {
					assertThat(new String(stored.accessToken(), StandardCharsets.ISO_8859_1).contains(ACCESS_TOKEN))
							.isFalse();
					assertThat(new String(stored.refreshToken(), StandardCharsets.ISO_8859_1).contains(REFRESH_TOKEN))
							.isFalse();
					assertThat(ACCESS_TOKEN.equals(encryptor.decrypt(stored.accessToken()).reveal())).isTrue();
					assertThat(REFRESH_TOKEN.equals(encryptor.decrypt(stored.refreshToken()).reveal())).isTrue();
				})
				.verifyComplete();
	}

	@Test
	void aChannelTrackedUnderAnotherBrandKeepsItsBrandAndStaffSeeANotice() {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		admin.post().uri("/api/brands/{id}/handles", nba).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange().expectStatus().isCreated();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "Basketball")));
		owner.startYouTube();
		owner.comeBackFromGoogle();

		owner.pick(NBA_CHANNEL);

		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].brandName").isEqualTo("NBA")
				.jsonPath("$[0].authorized").isEqualTo(true);
		admin.get().uri("/api/handles/{id}/authorizations", onlyHandleId(admin)).exchange()
				.expectBody()
				.jsonPath("$[0].keptUnderAnotherBrand").isEqualTo(true)
				.jsonPath("$[0].linkBrandName").isEqualTo("Basketball");
	}

	@Test
	void aNewGrantReplacesTheActiveAuthorizationWipingItsTokensAndDeletingNothing() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));
		OwnerBrowser first = new OwnerBrowser(client, platformApi, link);
		first.startYouTube();
		first.comeBackFromGoogle();
		first.pick(NBA_CHANNEL);
		clock.advance(Duration.ofMinutes(10));
		OwnerBrowser second = new OwnerBrowser(client, platformApi, link);
		second.startYouTube();
		second.comeBackFromGoogle();

		second.pick(NBA_CHANNEL);

		long handle = onlyHandleId(admin);
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedAt").isEqualTo("2026-01-01T00:10:00Z")
				.jsonPath("$[1].state").isEqualTo("REPLACED")
				.jsonPath("$[1].endedAt").isEqualTo("2026-01-01T00:10:00Z");
		StepVerifier.create(authorizationRows.tokensOfHandle(handle))
				.assertNext(stored -> {
					assertThat(stored.get(0).state()).isEqualTo("REPLACED");
					assertThat(stored.get(0).accessToken() == null && stored.get(0).refreshToken() == null)
							.as("the Replaced Authorization's tokens are wiped").isTrue();
					assertThat(stored.get(1).accessToken() != null).isTrue();
				})
				.verifyComplete();
	}

	@Test
	void aGrantOnAHandleWhoseAuthorizationExpiredReconnectsItAndClosesItsAlert() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));
		OwnerBrowser first = new OwnerBrowser(client, platformApi, link);
		first.startYouTube();
		first.comeBackFromGoogle();
		first.pick(NBA_CHANNEL);
		long handle = onlyHandleId(admin);
		long expired = authorizationIdsOfHandle(admin, handle).getFirst();
		authorizationRows.expire(expired, TestClock.START);
		alerts.check().block();
		clock.advance(Duration.ofDays(3));
		OwnerBrowser reconnect = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "Basketball")));
		reconnect.startYouTube();
		reconnect.comeBackFromGoogle();

		reconnect.pick(NBA_CHANNEL);

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[1].id").isEqualTo(expired)
				.jsonPath("$[1].state").isEqualTo("REPLACED")
				.jsonPath("$[1].endedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[1].revokesAt").doesNotExist();
		StepVerifier.create(authorizationRows.tokensOfHandle(handle).map(List::getFirst))
				.assertNext(replaced -> assertThat(replaced.accessToken() == null && replaced.refreshToken() == null)
						.as("the Replaced Authorization's tokens are wiped").isTrue())
				.verifyComplete();
		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.authorization").isEqualTo("AUTHORIZED");
		alerts.check().block();
		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$[?(@.kind == 'EXPIRED_AUTHORIZATION')].state").isEqualTo("CLOSED");
	}

	@Test
	void theConfirmationOfWhatWasConnectedSurvivesAReload() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();
		owner.pick(NBA_CHANNEL);

		owner.done()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.platformName").isEqualTo("YouTube")
				.jsonPath("$.connected").isEqualTo(List.of("@nba"))
				.jsonPath("$.linkToken").doesNotExist();
	}

	@Test
	void withoutAnythingConnectedInThisBrowserTheConfirmationSaysToOpenTheLinkAgain() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));

		owner.done().expectStatus().isBadRequest();
	}

	@Test
	void aPickWithoutItsListOfAccountsIsRefused() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();

		owner.pickRequestWith(Map.of()).expectStatus().isBadRequest();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void pickingNothingStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();

		owner.pick().jsonPath("$.connected").isEmpty();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}
}
