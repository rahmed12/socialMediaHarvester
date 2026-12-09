package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static com.harvester.socialmediaharvester.controller.ConnectLinkControllerTest.linkPath;
import static com.harvester.socialmediaharvester.support.ConnectedHandles.authorizationIdsOfHandle;
import static com.harvester.socialmediaharvester.support.ConnectedHandles.onlyHandleId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.security.TokenEncryptor;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.OwnerBrowser;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * An account owner connects Instagram or Facebook (Meta's login stubbed) and picks accounts;
 * each pick becomes an Authorization holding the Page token, never the user token.
 */
@AppTest
class ConnectPageMetaTest {

	private static final String INSTAGRAM_NBA = "17841401441775531";
	private static final String NBA_PAGE_TOKEN = "EAAfixture-page-token-of-nba";
	private static final String FACEBOOK_TEST_PAGE = "109876543210987";
	private static final String TEST_PAGE_TOKEN = "page-token-for-harvester-test-page";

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

	@Test
	void eachPickedInstagramAccountBecomesAnAuthorizationHoldingItsPageTokenAndNotTheUserToken() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, brand));
		owner.start("instagram");

		String pick = owner.comeBackFromMetaForInstagram();
		assertThat(pick).contains("@nba").contains("@nbahistory").contains("Jane Owner")
				.doesNotContain("NBA Store");
		String done = owner.pickOn("instagram", INSTAGRAM_NBA);

		assertThat(done).contains("Instagram accounts connected").contains("@nba").doesNotContain("@nbahistory");
		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].platform").isEqualTo("instagram")
				.jsonPath("$[0].name").isEqualTo("@nba")
				.jsonPath("$[0].platformAccountId").isEqualTo(INSTAGRAM_NBA)
				.jsonPath("$[0].authorized").isEqualTo(true);
		long handle = onlyHandleId(admin);
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedByUserId").isEqualTo("10161234567890123")
				.jsonPath("$[0].grantedByName").isEqualTo("Jane Owner");
		StepVerifier.create(authorizationRows.tokensOfHandle(handle).map(List::getFirst))
				.assertNext(stored -> {
					assertThat(NBA_PAGE_TOKEN.equals(encryptor.decrypt(stored.accessToken()).reveal()))
							.as("the Authorization holds the Page token").isTrue();
					assertThat(stored.refreshToken() == null).as("no refresh token, and never the user token").isTrue();
				})
				.verifyComplete();
	}

	@Test
	void reconnectingAMetaHandleWipesTheTokenItsDisconnectKept() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));
		OwnerBrowser first = new OwnerBrowser(client, platformApi, link);
		first.start("instagram");
		first.comeBackFromMetaForInstagram();
		first.pickOn("instagram", INSTAGRAM_NBA);
		long handle = onlyHandleId(admin);
		long disconnected = authorizationIdsOfHandle(admin, handle).getFirst();
		admin.post().uri("/api/authorizations/{id}/disconnection", disconnected).exchange()
				.expectStatus().isNoContent();
		clock.advance(Duration.ofMinutes(10));
		OwnerBrowser reconnect = new OwnerBrowser(client, platformApi, link);
		reconnect.start("instagram");
		reconnect.comeBackFromMetaForInstagram();

		reconnect.pickOn("instagram", INSTAGRAM_NBA);

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[1].id").isEqualTo(disconnected)
				.jsonPath("$[1].state").isEqualTo("REVOKED")
				.jsonPath("$[1].revokedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[1].canTurnBackOn").isEqualTo(false);
		StepVerifier.create(authorizationRows.tokensOfHandle(handle))
				.assertNext(stored -> {
					assertThat(stored.get(0).accessToken() == null && stored.get(0).refreshToken() == null)
							.as("the old Authorization's kept token is wiped").isTrue();
					assertThat(stored.get(1).accessToken() != null).as("the new one holds the new token").isTrue();
				})
				.verifyComplete();
	}

	@Test
	void eachPickedFacebookPageBecomesAnAuthorizationHoldingItsPageTokenAndNotTheUserToken() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "Harvester");
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, brand));
		owner.start("facebook");

		String pick = owner.comeBackFromMetaForFacebook();
		assertThat(pick).contains("@harvestertestpage").contains("Harvester Second Page").contains("Jane Owner");
		String done = owner.pickOn("facebook", FACEBOOK_TEST_PAGE);

		assertThat(done).contains("Facebook accounts connected").contains("@harvestertestpage")
				.doesNotContain("Harvester Second Page");
		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].platform").isEqualTo("facebook")
				.jsonPath("$[0].name").isEqualTo("@harvestertestpage")
				.jsonPath("$[0].platformAccountId").isEqualTo(FACEBOOK_TEST_PAGE)
				.jsonPath("$[0].authorized").isEqualTo(true);
		long handle = onlyHandleId(admin);
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedByUserId").isEqualTo("10161234567890123")
				.jsonPath("$[0].grantedByName").isEqualTo("Jane Owner");
		StepVerifier.create(authorizationRows.tokensOfHandle(handle).map(List::getFirst))
				.assertNext(stored -> {
					assertThat(TEST_PAGE_TOKEN.equals(encryptor.decrypt(stored.accessToken()).reveal()))
							.as("the Authorization holds the Page token").isTrue();
					assertThat(stored.refreshToken() == null).as("no refresh token, and never the user token").isTrue();
				})
				.verifyComplete();
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}
}
