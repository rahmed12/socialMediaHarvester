package com.harvester.socialmediaharvester.platform.instagram;

import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.APP_SECRET;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.CALLS;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.RATE_LIMIT;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.SYSTEM_USER_TOKEN;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.nbaRequest;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.queueTheNbaPages;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.CallCost;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/**
 * Without {@code INSTAGRAM_DISCOVERY_ACCOUNT_ID}, Instagram finds its discovery account itself: the one Instagram
 * professional account linked to a Page the System User can see ({@code GET /me/accounts}).
 */
class InstagramDiscoveryAccountTest {

	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
	private static final String FACEBOOK_SYSTEM_USER_TOKEN = "facebook-system-user-token-for-discovery-test";
	/** The account linked to the one Page in {@code me-accounts-discovery-page-2.json}. */
	private static final String FOUND_ACCOUNT = "17841400000000777";
	/** HMAC-SHA256 of the contract test's token keyed with its app secret, worked out with {@code openssl dgst}. */
	private static final String APP_SECRET_PROOF = "7aba1a668814e6d3753c7924d089299d4117bf9d609c57e42e5f3d799ffebeef";

	private final PlatformApiStub graphApi = new PlatformApiStub();
	private final InstagramPlatform instagram = platform("", SYSTEM_USER_TOKEN, null);

	@AfterEach
	void stopStub() {
		graphApi.close();
	}

	@Test
	void withoutTheSettingTheOnlyLinkedAccountIsFoundThroughEveryPageOfThePagesAndUsed() throws InterruptedException {
		queueTheOneLinkedAccount();
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		StepVerifier.create(instagram.lookUpAccountId("@nba", rateLimit)).expectNextCount(1).verifyComplete();

		RecordedRequest firstPage = graphApi.takeRequest();
		assertThat(firstPage.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/me/accounts");
		assertThat(firstPage.getUrl().queryParameter("fields")).isEqualTo("name,instagram_business_account");
		assertThat(firstPage.getUrl().queryParameter("after")).isNull();
		assertThat(APP_SECRET_PROOF.equals(firstPage.getUrl().queryParameter("appsecret_proof")))
				.as("the appsecret_proof is sent").isTrue();
		assertThat(sentWith(firstPage, SYSTEM_USER_TOKEN)).as("the token is sent in the header").isTrue();
		assertThat(firstPage.getUrl().toString().contains(SYSTEM_USER_TOKEN)).as("the token is in the URL").isFalse();
		RecordedRequest secondPage = graphApi.takeRequest();
		assertThat(secondPage.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/me/accounts");
		assertThat(secondPage.getUrl().queryParameter("after")).isEqualTo("NTU1MDAwMDAwMDAwMDAwMQZDZD");
		assertThat(graphApi.takeRequest().getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/" + FOUND_ACCOUNT);
		assertThat(rateLimit.charged()).as("every call is charged").hasSize(3);
	}

	@Test
	void theFoundAccountIsKeptForTheAppsLifetime() {
		queueTheOneLinkedAccount();
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");

		StepVerifier.create(instagram.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();
		StepVerifier.create(instagram.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		assertThat(graphApi.requestsReceived()).isEqualTo(4);
	}

	@Test
	void moreThanOneLinkedAccountFailsListingThemAndAsksForTheSettingAndIsNotKept() {
		graphApi.enqueueRecorded("instagram/me-accounts-discovery-two-accounts.json");
		graphApi.enqueueRecorded("instagram/me-accounts-discovery-two-accounts.json");

		for (int attempt = 0; attempt < 2; attempt++) {
			StepVerifier.create(instagram.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
					.expectErrorSatisfies(failure -> {
						assertThat(failure).isInstanceOf(SystemCredentialFailedException.class);
						assertThat(failure.getMessage()).contains("INSTAGRAM_DISCOVERY_ACCOUNT_ID")
								.contains("Harvester Discovery Page").contains("17841400000000777")
								.contains("Harvester Second Page").contains("17841400000000888");
						assertThat(failure.getMessage().contains(SYSTEM_USER_TOKEN)).as("the token is named").isFalse();
					})
					.verify();
		}
		assertThat(graphApi.requestsReceived()).as("a failed lookup is asked again").isEqualTo(2);
	}

	@Test
	void noLinkedAccountIsAFailedSystemCredentialWithAHintAboutTheSystemUsersPageAccess() {
		graphApi.enqueueRecorded("instagram/me-accounts-discovery-none.json");

		StepVerifier.create(instagram.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(SystemCredentialFailedException.class);
					assertThat(failure.getMessage()).contains("INSTAGRAM_DISCOVERY_ACCOUNT_ID")
							.contains("PLATFORM_SEC_INSTA_SYSTEM_USER_TOKEN").contains("Business Settings");
				})
				.verify();
		assertThat(graphApi.requestsReceived()).isEqualTo(1);
	}

	@Test
	void theSettingAlwaysWinsAndNothingIsLookedUp() throws InterruptedException {
		InstagramPlatform withTheSetting = platform("17841400000000001", SYSTEM_USER_TOKEN, null);
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");

		StepVerifier.create(withTheSetting.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		assertThat(graphApi.requestsReceived()).isEqualTo(1);
		assertThat(graphApi.takeRequest().getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/17841400000000001");
	}

	@Test
	void aHarvestFindsTheAccountFirstAndCountsTheCalls() {
		queueTheOneLinkedAccount();
		queueTheNbaPages(graphApi);

		StepVerifier.create(instagram.harvester().harvest(nbaRequest(List.of()), FakeRateLimitCounter.unlimited()))
				.assertNext(harvest -> {
					assertThat(harvest.posts()).isNotEmpty();
					assertThat(harvest.calls()).extracting(CallCost::endpoint).containsExactly("me/accounts",
							"me/accounts", "business_discovery", "business_discovery");
				})
				.verifyComplete();
	}

	@Test
	void whenMetaRejectsInstagramsOwnTokenTheLookupFallsBackToFacebooks() throws InterruptedException {
		InstagramPlatform withBoth = platform("", SYSTEM_USER_TOKEN, FACEBOOK_SYSTEM_USER_TOKEN);
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		queueTheOneLinkedAccount();
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");

		StepVerifier.create(withBoth.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		assertThat(sentWith(graphApi.takeRequest(), SYSTEM_USER_TOKEN)).as("Instagram's token is tried first").isTrue();
		for (int call = 0; call < 3; call++) {
			assertThat(sentWith(graphApi.takeRequest(), FACEBOOK_SYSTEM_USER_TOKEN)).as("Facebook's token is sent")
					.isTrue();
		}
	}

	private void queueTheOneLinkedAccount() {
		graphApi.enqueueRecorded("instagram/me-accounts-discovery-page-1.json");
		graphApi.enqueueRecorded("instagram/me-accounts-discovery-page-2.json");
	}

	private InstagramPlatform platform(String discoveryAccountId, String instagramToken, String facebookToken) {
		InstagramSettings settings = new InstagramSettings(true, graphApi.baseUrl() + "/facebook-graph", "v27.0",
				discoveryAccountId, new Secret(instagramToken), new Secret(facebookToken), new Secret(APP_SECRET), 50,
				14, null, CALLS, RATE_LIMIT);
		return new InstagramPlatform(settings, InstagramHarvesterContractTest.LOGIN, WebClient.builder(),
				Clock.fixed(NOW, ZoneOffset.UTC), InstagramHarvesterContractTest.SCHEDULING,
				InstagramHarvesterContractTest.RETENTION);
	}

	/** Compared as a boolean, so a failure never prints a token. */
	private static boolean sentWith(RecordedRequest request, String token) {
		return ("Bearer " + token).equals(request.getHeaders().get("Authorization"));
	}
}
