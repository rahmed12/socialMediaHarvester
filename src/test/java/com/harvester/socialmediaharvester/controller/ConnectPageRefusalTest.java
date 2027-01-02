package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.ConnectLinkControllerTest.linkPath;
import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.MetaRateLimitRefusals;
import com.harvester.socialmediaharvester.support.OwnerBrowser;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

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

		owner.problemAfter(owner.callback("code=code-from-google&state=" + owner.state()))
				.expectStatus().isBadRequest()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Please grant these permissions, then try again:")
				.jsonPath("$.missingPermissions")
				.isEqualTo(List.of("View YouTube Analytics reports for your YouTube content"))
				.jsonPath("$.retry.platformKey").isEqualTo("youtube")
				.jsonPath("$.retry.linkToken").doesNotExist();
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

		owner.problemAfter(owner.callback("code=code-from-google&state=" + owner.state()))
				.expectStatus().isEqualTo(503)
				.expectBody()
				.jsonPath("$.detail").isEqualTo("YouTube's Rate Limit is used up; try again after it resets")
				.jsonPath("$.retry.platformKey").isEqualTo("youtube");
		assertThat(platformApi.requestsReceived()).as("the token and user info only").isEqualTo(2);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "instagram", "facebook" })
	void aMetaCodeExchangeRefusedForTheRateLimitSaysItIsUsedUpAndTheOwnerMayStartAgain(String platformKey) {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.start(platformKey);
		MetaRateLimitRefusals.enqueue(platformApi, MetaRateLimitRefusals.APPLICATION_REQUEST_LIMIT);
		String platformName = platforms.switchedOn(platformKey).displayName();

		owner.problemAfter(owner.callback(platformKey, "code=code-from-meta&state=" + owner.state()))
				.expectStatus().isEqualTo(503)
				.expectBody()
				.jsonPath("$.detail").isEqualTo(platformName + "'s Rate Limit is used up; try again after it resets")
				.jsonPath("$.retry.platformKey").isEqualTo(platformKey);
		assertThat(platformApi.requestsReceived()).as("no call after the refused code exchange").isEqualTo(1);
		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn(platformKey), CollectionRunKind.MANUAL))
				.as("the Platform's Collection Runs pause").expectNext(false).verifyComplete();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void aCallbackWhoseStateDoesNotMatchIsRefused() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();

		owner.problemAfter(owner.callback("code=code-from-google&state=forged"))
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.detail").isEqualTo("This sign-in does not belong to a Connect Link opened in this "
						+ "browser. Open your Connect Link again")
				.jsonPath("$.retry").doesNotExist();
		owner.accounts().expectStatus().isBadRequest();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void anOwnerWhoDeclinesAtGoogleIsToldNothingWasConnected() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();

		owner.problemAfter(owner.callback("error=access_denied&state=" + owner.state()))
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.detail").isEqualTo("You did not grant access, so nothing was connected")
				.jsonPath("$.retry.platformKey").isEqualTo("youtube");
	}

	@Test
	void aLinkThatExpiresDuringTheLoginConnectsNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();
		clock.advance(Duration.ofHours(1));

		owner.pickRequest(NBA_CHANNEL)
				.expectStatus().isNotFound()
				.expectBody().jsonPath("$.detail").isEqualTo("This Connect Link has expired or was cancelled. "
						+ "Ask the person who sent it for a new one");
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

		owner.problemAfter(owner.callback("instagram", "code=code-from-meta&state=" + owner.state()))
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.missingPermissions")
				.isEqualTo(List.of("View insights of the Instagram account connected to your Page"));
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

		owner.problemAfter(owner.callback("facebook", "code=code-from-meta&state=" + owner.state()))
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.missingPermissions").isEqualTo(List.of("Read Insights of your Page and its posts"));
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}
}
