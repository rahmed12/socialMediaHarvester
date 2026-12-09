package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static com.harvester.socialmediaharvester.controller.ConnectLinkControllerTest.linkPath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.OwnerBrowser;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * A Connect Link login that cannot finish: a missing permission, a forged state, a decline, an expired link
 * or a spent Rate Limit; each tells the owner why and stores nothing.
 */
@AppTest
class ConnectPageRefusalTest {

	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Test
	void aMissingPermissionIsRefusedWithAPleaseGrantMessageAndStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		platformApi.enqueueRecorded("youtube/oauth-token-without-analytics.json");
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");

		String page = owner.callback("code=code-from-google&state=" + owner.state())
				.expectStatus().isBadRequest()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Please grant these permissions")
				.contains("View YouTube Analytics reports for your YouTube content")
				.contains("Try again");
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void theOwnersChannelsAreListedOnlyWhileYouTubesRateLimitHasRoom() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.MANUAL)
				.charge(youTubeSettings.rateLimit().dailyCap())
				.block();
		platformApi.enqueueRecorded("youtube/oauth-token-granted.json");
		platformApi.enqueueRecorded("youtube/oauth-userinfo.json");

		String page = owner.callback("code=code-from-google&state=" + owner.state())
				.expectStatus().isEqualTo(503)
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("YouTube has reached its limit for today").contains("Try again");
		assertThat(platformApi.requestsReceived()).as("the token and user info only").isEqualTo(2);
	}

	@Test
	void aCallbackWhoseStateDoesNotMatchIsRefused() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();

		owner.callback("code=code-from-google&state=forged").expectStatus().isBadRequest();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void anOwnerWhoDeclinesAtGoogleIsToldNothingWasConnected() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();

		String page = owner.callback("error=access_denied&state=" + owner.state())
				.expectStatus().isBadRequest()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("You did not grant access, so nothing was connected.");
	}

	@Test
	void aLinkThatExpiresDuringTheLoginConnectsNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();
		clock.advance(Duration.ofHours(1));

		owner.post(owner.link() + "/youtube/accounts", NBA_CHANNEL).expectStatus().isNotFound();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void anInstagramLoginWithoutTheInsightsPermissionIsRefusedAndStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.start("instagram");
		platformApi.enqueueRecorded("meta/oauth-access-token.json");
		platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
		platformApi.enqueueRecorded("meta/permissions-instagram-without-insights.json");

		String page = owner.callback("instagram", "code=code-from-meta&state=" + owner.state())
				.expectStatus().isBadRequest()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Please grant these permissions")
				.contains("View insights of the Instagram account connected to your Page");
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void aFacebookLoginWithoutTheInsightsPermissionIsRefusedAndStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "Harvester")));
		owner.start("facebook");
		platformApi.enqueueRecorded("meta/oauth-access-token.json");
		platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
		platformApi.enqueueRecorded("meta/permissions-facebook-without-insights.json");

		String page = owner.callback("facebook", "code=code-from-meta&state=" + owner.state())
				.expectStatus().isBadRequest()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Please grant these permissions")
				.contains("Read Insights of your Page and its posts");
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}
}
