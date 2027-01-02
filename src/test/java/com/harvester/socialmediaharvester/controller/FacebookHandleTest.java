package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.facebook.FacebookSettings;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.Handles;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.MetaRateLimitRefusals;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;

import reactor.test.StepVerifier;

/**
 * Facebook Pages end to end: only our own test Page while the public-pages flag is off, feed and Reels normalized,
 * Facebook's own Rate Limit, apart from Instagram's, and the flag on the Rate Limits screen.
 */
@AppTest
@ExtendWith(OutputCaptureExtension.class)
class FacebookHandleTest {

	private static final String TEST_PAGE = "109876543210987";
	private static final String TEST_PAGE_TOKEN = "page-token-for-harvester-test-page";

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	Handles handles;

	@Autowired
	CollectedRows collectedRows;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	FacebookSettings facebookSettings;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Test
	void anAdminAddsOurOwnTestPage() {
		WebTestClient admin = admin();
		platformApi.enqueueRecorded("facebook/me-accounts.json");

		addHandle(admin, addBrand(admin, "Harvester"), "@harvestertestpage").expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.platform").isEqualTo("facebook")
				.jsonPath("$.platformName").isEqualTo("Facebook")
				.jsonPath("$.name").isEqualTo("@harvestertestpage");
	}

	@Test
	void aPageWeDoNotOwnIsRefusedWithAClearMessageWhileThePublicPagesFlagIsOff() {
		WebTestClient admin = admin();
		platformApi.enqueueRecorded("facebook/me-accounts.json");

		addHandle(admin, addBrand(admin, "Someone"), "@someoneelsespage").expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("Only our own Facebook Pages can be collected while "
						+ "facebook.public-pages-enabled is off (Meta hasn't approved Page Public Content Access "
						+ "yet), and this Page isn't one of ours");
	}

	@Test
	void aManualRunNormalizesTheFeedAndTheReelsWithReactionsAsLikesAndMissingSharesAsNotGiven(
			CapturedOutput output) {
		WebTestClient admin = admin();
		long handle = testPageHandle(admin);
		handles.queueFacebookTestHandleHarvest();

		CollectionRun run = manualRuns.run(admin, handle);
		assertThat(run.status()).isEqualTo(CollectionRunStatus.COMPLETED);
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$[0].status").isEqualTo("COMPLETED")
				.jsonPath("$[0].postsCollected").isEqualTo(5)
				.jsonPath("$[0].followers").isEqualTo(1842);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(5)
				.jsonPath("$[0].platformPostId").isEqualTo(TEST_PAGE + "_122100000000000003")
				.jsonPath("$[0].postType").isEqualTo("IMAGE")
				.jsonPath("$[0].nativeType").isEqualTo("added_photos")
				.jsonPath("$[0].publishedAt").isEqualTo("2025-12-31T18:30:00Z")
				.jsonPath("$[0].text").isEqualTo("New Year's Eve at the arena")
				.jsonPath("$[0].latestMetrics.likes").isEqualTo(57)
				.jsonPath("$[0].latestMetrics.comments").isEqualTo(9)
				.jsonPath("$[0].latestMetrics.shares").isEqualTo(4)
				.jsonPath("$[0].latestMetrics.views").doesNotExist()
				.jsonPath("$[1].platformPostId").isEqualTo("1234567890123401")
				.jsonPath("$[1].postType").isEqualTo("REEL")
				.jsonPath("$[1].nativeType").isEqualTo("reel")
				.jsonPath("$[1].durationSeconds").isEqualTo(27.4)
				.jsonPath("$[1].permalink").isEqualTo("https://www.facebook.com/reel/1234567890123401/")
				.jsonPath("$[1].text").isEqualTo("Warm-up routine before the big game")
				.jsonPath("$[1].thumbnailUrl").isEqualTo("https://scontent.xx.fbcdn.net/v/t15.5256-10/warmup_n.jpg")
				.jsonPath("$[1].latestMetrics.likes").isEqualTo(100)
				.jsonPath("$[1].latestMetrics.shares").doesNotExist()
				.jsonPath("$[2].postType").isEqualTo("TEXT")
				.jsonPath("$[2].latestMetrics.likes").isEqualTo(23)
				.jsonPath("$[2].latestMetrics.shares").doesNotExist()
				.jsonPath("$[3].postType").isEqualTo("LINK")
				.jsonPath("$[3].latestMetrics.shares").isEqualTo(1)
				.jsonPath("$[4].postType").isEqualTo("VIDEO");

		long runId = run.id();
		StepVerifier.create(collectedRows.rawPayloadsOfRun(runId))
				.assertNext(rows -> assertThat(rows).extracting(payload -> payload.split(" ")[2])
						.containsExactlyInAnyOrder("page", "feed", "feed", "feed", "feed", "video_reels"))
				.verifyComplete();
		List<?> posts = admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody(List.class).returnResult().getResponseBody();
		Object newestPost = ((Map<?, ?>) posts.get(0)).get("id");
		String rawPayload = admin.get().uri("/api/posts/{id}/raw-payload", newestPost).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
		assertThat(rawPayload).as("each reaction type's count stays in the Raw Payload")
				.contains("reactions_love").contains("reactions_haha");
		assertThat(rawPayload.contains("access_token")).as("a Raw Payload holds a token").isFalse();
		assertThat(output.getAll().contains(TEST_PAGE_TOKEN)).as("the Page token is logged").isFalse();
		assertThat(output.getAll().contains(systemUserToken())).as("the System User token is logged").isFalse();
	}

	@Test
	void instagramReachingItsRateLimitLeavesFacebooksRunsGoing() {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		platformApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");
		long instagram = handleId(addHandle(admin, nba, "@nba", "instagram"));
		long facebook = testPageHandle(admin);
		platformApi.enqueueRecorded("instagram/error-application-request-limit.json", 403, Map.of());
		assertThat(manualRuns.run(admin, instagram).status()).isEqualTo(CollectionRunStatus.PARTIAL);
		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn("instagram"), CollectionRunKind.MANUAL))
				.as("Instagram's Collection Runs pause").expectNext(false).verifyComplete();
		handles.queueFacebookTestHandleHarvest();

		assertThat(manualRuns.run(admin, facebook).status())
				.as("the Facebook Manual Run starts while Instagram's Rate Limit is paused")
				.isEqualTo(CollectionRunStatus.COMPLETED);
	}

	@Test
	void aLookupMetaRefusesForItsAppRateLimitSaysTheRateLimitIsUsedUpAndPausesRuns() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		MetaRateLimitRefusals.enqueue(platformApi, MetaRateLimitRefusals.APPLICATION_REQUEST_LIMIT);

		addHandle(admin, brand, "@harvestertestpage").expectStatus().isEqualTo(503)
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Facebook's Rate Limit is used up; try again after it resets");

		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn("facebook"), CollectionRunKind.MANUAL))
				.as("Facebook's Collection Runs pause").expectNext(false).verifyComplete();
		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn("instagram"), CollectionRunKind.MANUAL))
				.as("Instagram's Collection Runs still start").expectNext(true).verifyComplete();
	}

	@ParameterizedTest(name = "code {0}")
	@ValueSource(ints = { MetaRateLimitRefusals.USER_REQUEST_LIMIT,
		MetaRateLimitRefusals.INSTAGRAM_BUSINESS_USE_CASE_LIMIT })
	void aLookupMetaRefusesForAnotherRateLimitSaysTheRateLimitIsUsedUpWithoutPausingRuns(int code) {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		MetaRateLimitRefusals.enqueue(platformApi, code);

		addHandle(admin, brand, "@harvestertestpage").expectStatus().isEqualTo(503)
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Facebook's Rate Limit is used up; try again after it resets");

		StepVerifier.create(rateLimits.hasRoom(platforms.switchedOn("facebook"), CollectionRunKind.MANUAL))
				.as("Facebook's Collection Runs go on").expectNext(true).verifyComplete();
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "OPERATOR", "ADMIN" })
	void theRateLimitsScreenShowsThePublicPagesFlagOff(Role role) {
		signIn.asA(role).get().uri("/api/rate-limits/flags").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].platform").isEqualTo("facebook")
				.jsonPath("$[0].platformName").isEqualTo("Facebook")
				.jsonPath("$[0].setting").isEqualTo("facebook.public-pages-enabled")
				.jsonPath("$[0].on").isEqualTo(false);
	}

	@Test
	void viewersMayNotSeeTheFlags() {
		signIn.asA(Role.VIEWER).get().uri("/api/rate-limits/flags").exchange()
				.expectStatus().isForbidden();
	}

	private long testPageHandle(WebTestClient admin) {
		return handles.addFacebookTestHandle(admin, addBrand(admin, "Harvester"));
	}

	private static long handleId(WebTestClient.ResponseSpec added) {
		Map<?, ?> handle = added.expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}

	private static WebTestClient.ResponseSpec addHandle(WebTestClient admin, long brand, String name) {
		return addHandle(admin, brand, name, "facebook");
	}

	private static WebTestClient.ResponseSpec addHandle(WebTestClient admin, long brand, String name,
			String platform) {
		return admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", platform, "name", name)).exchange();
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}

	private String systemUserToken() {
		return facebookSettings.systemUserToken().reveal();
	}
}
