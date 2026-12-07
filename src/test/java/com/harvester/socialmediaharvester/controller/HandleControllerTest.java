package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.HandleRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import mockwebserver3.RecordedRequest;

/** Admins add YouTube Handles to Brands by name; the Platform resolves the name to its account id. */
@AppTest
class HandleControllerTest {

	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String KNOWN = "youtube/channels-for-handle-known.json";
	private static final String UNKNOWN = "youtube/channels-for-handle-unknown.json";

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Autowired
	HandleRows handleRows;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Test
	void anAdminAddsAYouTubeHandleByNameAndItIsResolvedToItsChannel() throws InterruptedException {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		platformApi.enqueueRecorded(KNOWN);

		admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.name").isEqualTo("@NBA")
				.jsonPath("$.platform").isEqualTo("youtube")
				.jsonPath("$.platformName").isEqualTo("YouTube")
				.jsonPath("$.platformAccountId").isEqualTo(NBA_CHANNEL)
				.jsonPath("$.brandId").isEqualTo(brand)
				.jsonPath("$.brandName").isEqualTo("NBA")
				.jsonPath("$.status").isEqualTo("ACTIVE");

		RecordedRequest lookup = platformApi.takeRequest();
		assertThat(lookup.getUrl().queryParameter("forHandle")).isEqualTo("@NBA");
		// Compared as a boolean, so a failure never prints the key.
		assertThat(youTubeSettings.apiKey().reveal().equals(lookup.getHeaders().get("X-goog-api-key")))
				.as("the configured API key is sent").isTrue();
	}

	@Test
	void theLookupIsChargedToYouTubesRateLimitAsAManualRunsUnit() {
		WebTestClient admin = admin();
		addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");

		admin.get().uri("/api/rate-limits").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[0].bucket").isEqualTo("data-api")
				.jsonPath("$[0].used").isEqualTo(1);
	}

	@Test
	void noLookupIsMadeOnceTheDaysUnitsAreUsedUp() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.MANUAL)
				.charge(youTubeSettings.rateLimit().dailyCap())
				.block();

		admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange()
				.expectStatus().isEqualTo(503)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail")
				.isEqualTo("YouTube's Rate Limit for today is used up; try again after it resets");

		assertThat(platformApi.requestsReceived()).as("calls made to YouTube").isZero();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void aNameYouTubeDoesNotKnowIsRefusedWithAClearMessage() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		platformApi.enqueueRecorded(UNKNOWN);

		admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@no-such-handle")).exchange()
				.expectStatus().isBadRequest()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("YouTube has no Handle with this name");

		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void anUnknownPlatformIsRefused() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");

		admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "myspace", "name", "@NBA")).exchange()
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("There is no Platform with this key");
	}

	@Test
	void aHandleBelongsToOneBrandOnly() {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		long other = addBrand(admin, "Other");
		addYouTubeHandle(admin, platformApi, nba, "@NBA");
		platformApi.enqueueRecorded(KNOWN);

		admin.post().uri("/api/brands/{id}/handles", other).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@nba")).exchange()
				.expectStatus().isEqualTo(409)
				.expectBody().jsonPath("$.detail").isEqualTo("This Handle is already tracked under the Brand NBA");
	}

	@Test
	void anAdminFixesAHandleNameThatStillNamesTheSameChannel() {
		WebTestClient admin = admin();
		long handle = addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		platformApi.enqueueRecorded(KNOWN);

		admin.put().uri("/api/handles/{id}/name", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "@nba")).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.name").isEqualTo("@nba")
				.jsonPath("$.platformAccountId").isEqualTo(NBA_CHANNEL);
	}

	@Test
	void aFixedNameYouTubeDoesNotKnowIsRefused() {
		WebTestClient admin = admin();
		long handle = addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		platformApi.enqueueRecorded(UNKNOWN);

		admin.put().uri("/api/handles/{id}/name", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "@typo")).exchange()
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("YouTube has no Handle with this name");
	}

	@ParameterizedTest
	@EnumSource(Role.class)
	void everyRoleSeesTheHandlesScreenAndABrandsHandlesTab(Role role) {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		addBrand(admin, "Empty");
		addYouTubeHandle(admin, platformApi, nba, "@NBA");
		WebTestClient member = signIn.asA(role);

		member.get().uri("/api/handles").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].name").isEqualTo("@NBA")
				.jsonPath("$[0].brandName").isEqualTo("NBA")
				.jsonPath("$[0].platformName").isEqualTo("YouTube");
		member.get().uri("/api/brands/{id}/handles", nba).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$[0].name").isEqualTo("@NBA");
		member.get().uri("/api/platforms").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[0].key").isEqualTo("facebook")
				.jsonPath("$[0].name").isEqualTo("Facebook")
				.jsonPath("$[0].enabled").isEqualTo(true)
				.jsonPath("$[1].key").isEqualTo("instagram")
				.jsonPath("$[1].name").isEqualTo("Instagram")
				.jsonPath("$[1].enabled").isEqualTo(true)
				.jsonPath("$[2].key").isEqualTo("youtube")
				.jsonPath("$[2].name").isEqualTo("YouTube")
				.jsonPath("$[2].enabled").isEqualTo(true);
	}

	@Test
	void theBrandsListCountsHandlesPerPlatformAndShowsStoppedOnes() {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		long handle = addYouTubeHandle(admin, platformApi, nba, "@NBA");
		// Setup: no API stops a Handle yet (Collection Runs do, #36).
		handleRows.markStopped(handle).block();

		admin.get().uri("/api/brands").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[0].platforms.length()").isEqualTo(1)
				.jsonPath("$[0].platforms[0].platform").isEqualTo("youtube")
				.jsonPath("$[0].platforms[0].platformName").isEqualTo("YouTube")
				.jsonPath("$[0].platforms[0].handles").isEqualTo(1)
				.jsonPath("$[0].platforms[0].authorized").isEqualTo(0)
				.jsonPath("$[0].platforms[0].stopped").isEqualTo(1);
	}

	@Test
	void theBrandsListCountsHandlesWhoseAuthorizationNeedsAReconnectOrWasRevoked() {
		WebTestClient admin = admin();
		long handle = addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		long authorization = authorizationRows.authorize(handle, "access", "refresh",
				TestClock.START.plusSeconds(3600));
		authorizationRows.expire(authorization, TestClock.START);

		admin.get().uri("/api/brands").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[0].platforms[0].authorized").isEqualTo(0)
				.jsonPath("$[0].platforms[0].needsReconnect").isEqualTo(1)
				.jsonPath("$[0].platforms[0].revoked").isEqualTo(0);

		platformApi.enqueueRecorded("youtube/oauth-revoked.json");
		admin.post().uri("/api/authorizations/{id}/disconnection", authorization).exchange()
				.expectStatus().is2xxSuccessful();

		admin.get().uri("/api/brands").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$[0].platforms[0].needsReconnect").isEqualTo(0)
				.jsonPath("$[0].platforms[0].revoked").isEqualTo(1);
	}

	@Test
	void aRemovedHandleIsHiddenButItsRowIsKept() {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		long handle = addYouTubeHandle(admin, platformApi, nba, "@NBA");

		admin.delete().uri("/api/handles/{id}", handle).exchange().expectStatus().isNoContent();

		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
		admin.get().uri("/api/brands/{id}/handles", nba).exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
		admin.get().uri("/api/brands").exchange().expectBody().jsonPath("$[0].platforms.length()").isEqualTo(0);
	}

	@Test
	void removingABrandRemovesItsHandles() {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		addYouTubeHandle(admin, platformApi, nba, "@NBA");

		admin.delete().uri("/api/brands/{id}", nba).exchange().expectStatus().isNoContent();

		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void aRemovedHandleKeepsItsDataAndCanBeAddedAgainUnderAnotherBrand() {
		WebTestClient admin = admin();
		long handle = addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		admin.delete().uri("/api/handles/{id}", handle).exchange().expectStatus().isNoContent();
		long other = addBrand(admin, "Basketball");

		long again = addYouTubeHandle(admin, platformApi, other, "@NBA");

		assertThat(again).isEqualTo(handle);
		admin.get().uri("/api/handles").exchange()
				.expectBody().jsonPath("$[0].brandName").isEqualTo("Basketball");
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "VIEWER", "OPERATOR" })
	void onlyAdminsChangeHandles(Role role) {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		long handle = addYouTubeHandle(admin, platformApi, brand, "@NBA");
		WebTestClient member = signIn.asA(role).mutateWith(csrf());

		member.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange()
				.expectStatus().isForbidden();
		member.put().uri("/api/handles/{id}/name", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "@nba")).exchange()
				.expectStatus().isForbidden();
		member.delete().uri("/api/handles/{id}", handle).exchange()
				.expectStatus().isForbidden();
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}

	static long addYouTubeHandle(WebTestClient admin, PlatformApiStub platformApi, long brand, String name) {
		platformApi.enqueueRecorded(KNOWN);
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}
}
