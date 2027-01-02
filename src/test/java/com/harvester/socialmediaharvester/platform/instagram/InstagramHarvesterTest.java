package com.harvester.socialmediaharvester.platform.instagram;

import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.APP_SECRET;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.NBA_ACCOUNT;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.OWNER_PAGE_TOKEN;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.nbaRequestWithOwnerToken;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.queueTheOwnersNbaHarvest;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.SYSTEM_USER_TOKEN;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.nbaRequest;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.platformFor;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.queueOurDiscoveryAccount;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.queueTheNbaPages;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.settingsFor;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.exception.PlatformAccountNotFoundException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.model.ReportedUsage;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.MetaRateLimitRefusals;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/** What Instagram's Harvester and Handle lookup do beyond the shared contract: Meta's credentials, usage and errors. */
class InstagramHarvesterTest {

	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
	private static final String USAGE = "X-App-Usage";
	private static final String FACEBOOK_SYSTEM_USER_TOKEN = "facebook-system-user-token-for-instagram-test";

	/** HMAC-SHA256 of the contract test's token keyed with its app secret, worked out with {@code openssl dgst}. */
	private static final String APP_SECRET_PROOF = "7aba1a668814e6d3753c7924d089299d4117bf9d609c57e42e5f3d799ffebeef";

	private final PlatformApiStub graphApi = new PlatformApiStub();
	private final InstagramPlatform instagram = platformFor(graphApi, Clock.fixed(NOW, ZoneOffset.UTC));

	@AfterEach
	void stopStub() {
		graphApi.close();
	}

	@Test
	void sendsTheSystemUserTokenInAHeaderWithTheAppSecretProofAndNeverTheTokenInTheUrl() throws InterruptedException {
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");

		StepVerifier.create(instagram.lookUpAccountId("@nba",
				FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		graphApi.takeRequest(); // our discovery account's lookup
		RecordedRequest request = graphApi.takeRequest();
		assertThat(request.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/17841400000000001");
		assertThat(request.getUrl().queryParameter("fields")).isEqualTo("business_discovery.username(nba){id}");
		assertThat(APP_SECRET_PROOF.equals(request.getUrl().queryParameter("appsecret_proof")))
				.as("the appsecret_proof is sent").isTrue();
		// Compared as booleans, so a failure never prints the token.
		assertThat(("Bearer " + SYSTEM_USER_TOKEN).equals(request.getHeaders().get("Authorization")))
				.as("the token is sent in the Authorization header").isTrue();
		assertThat(request.getUrl().toString().contains(SYSTEM_USER_TOKEN)).as("the token is in the URL").isFalse();
	}

	@Test
	void pagesOnWithMetasAfterCursorAndAsksForTheAccountCountsOnlyOnce() throws InterruptedException {
		queueTheNbaPages(graphApi);

		harvest(nbaRequest(List.of()), FakeRateLimitCounter.unlimited());

		graphApi.takeRequest(); // our discovery account's lookup
		String firstFields = graphApi.takeRequest().getUrl().queryParameter("fields");
		String secondFields = graphApi.takeRequest().getUrl().queryParameter("fields");
		assertThat(firstFields).startsWith("business_discovery.username(nba){id,username,name,followers_count,"
				+ "media_count,media.limit(50){");
		assertThat(secondFields).startsWith("business_discovery.username(nba){media.after("
				+ "QVFIUmlfY0h3OGtkS0JZAWE9xbEtLRmVJWXBqbVVnZAG5SV0F0ZAkxPdG1sZAnNn).limit(50){");
	}

	@Test
	void theAccountPayloadHoldsTheCountsWithoutTheMedia() {
		queueTheNbaPages(graphApi);

		Harvest harvest = harvest(nbaRequest(List.of()), FakeRateLimitCounter.unlimited());

		assertThat(harvest.account().content()).contains("\"followers_count\":91834512")
				.doesNotContain("\"media\"");
	}

	@Test
	void passesMetasReportedUsageOnAfterEveryCall() {
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/business-discovery-page-1.json", 200,
				Map.of(USAGE, "{\"call_count\":3,\"total_time\":12,\"total_cputime\":4}"));
		graphApi.enqueueRecorded("instagram/business-discovery-page-2.json", 200,
				Map.of(USAGE, "{\"call_count\":4,\"total_time\":15,\"total_cputime\":5}"));
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		harvest(nbaRequest(List.of()), rateLimit);

		assertThat(rateLimit.reportedUsages())
				.containsExactly(new ReportedUsage(3, 12, 4), new ReportedUsage(4, 15, 5));
	}

	@Test
	void metasApplicationRequestLimitEndsThePartialHarvestAndIsReportedWithItsUsage() {
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/business-discovery-page-1.json");
		graphApi.enqueueRecorded("instagram/error-application-request-limit.json", 403,
				Map.of(USAGE, "{\"call_count\":11,\"total_time\":103,\"total_cputime\":40}"));
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		Harvest harvest = harvest(nbaRequest(List.of("18047712345678904")), rateLimit);

		assertThat(harvest.stoppedAtRateLimit()).isTrue();
		assertThat(harvest.posts()).hasSize(3);
		assertThat(harvest.gone()).as("a stopped listing says nothing is gone").isEmpty();
		assertThat(rateLimit.limitReachedReports()).isEqualTo(1);
		assertThat(rateLimit.reportedUsages()).containsExactly(new ReportedUsage(11, 103, 40));
		assertThat(harvest.calls()).as("the refused call counts").hasSize(3);
		assertThat(graphApi.requestsReceived()).as("a refusal is not retried").isEqualTo(3);
	}

	@Test
	void anotherRateLimitRefusalEndsThePartialHarvestWithoutPausingAndTheRefusedCallStillCounts() {
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/business-discovery-page-1.json");
		MetaRateLimitRefusals.enqueue(graphApi, MetaRateLimitRefusals.INSTAGRAM_BUSINESS_USE_CASE_LIMIT);
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		Harvest harvest = harvest(nbaRequest(List.of("18047712345678904")), rateLimit);

		assertThat(harvest.stoppedAtRateLimit()).isTrue();
		assertThat(harvest.posts()).hasSize(3);
		assertThat(rateLimit.limitReachedReports()).as("a call type's Rate Limit pauses nothing").isZero();
		assertThat(harvest.calls()).as("the refused call counts").hasSize(3);
		assertThat(graphApi.requestsReceived()).isEqualTo(3);
	}

	@Test
	void anUnknownUsernameDuringARunIsALastingProblemWithTheHandle() {
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/error-unknown-username.json", 400, Map.of());

		StepVerifier.create(instagram.harvester().harvest(nbaRequest(List.of()), FakeRateLimitCounter.unlimited()))
				.expectError(PlatformAccountNotFoundException.class)
				.verify();
	}

	@Test
	void aRefusedSystemUserTokenIsAFailedSystemCredentialAndNeverAnUnknownHandle() {
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());

		StepVerifier.create(instagram.harvester().harvest(nbaRequest(List.of()), FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(SystemCredentialFailedException.class);
					assertThat(failure.getMessage()).contains("PLATFORM_SEC_INSTA_SYSTEM_USER_TOKEN")
							.contains("PLATFORM_SEC_FB_SYSTEM_USER_TOKEN");
					assertThat(failure.getMessage().contains(SYSTEM_USER_TOKEN)).as("the token is named").isFalse();
				})
				.verify();
		StepVerifier.create(instagram.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectError(SystemCredentialFailedException.class)
				.verify();
	}

	@Test
	void aMissingSystemCredentialIsAFailedSystemCredentialNamingTheVariables() {
		InstagramSettings settings = settingsFor(graphApi.baseUrl(), "");
		InstagramPlatform withoutToken = new InstagramPlatform(settings, InstagramHarvesterContractTest.LOGIN,
				InstagramHarvesterContractTest.webClientFor(settings), Clock.fixed(NOW, ZoneOffset.UTC),
				InstagramHarvesterContractTest.SCHEDULING, InstagramHarvesterContractTest.RETENTION);

		StepVerifier.create(withoutToken.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(SystemCredentialFailedException.class);
					assertThat(failure.getMessage())
							.contains("PLATFORM_SEC_INSTA_SYSTEM_USER_TOKEN (else PLATFORM_SEC_FB_SYSTEM_USER_TOKEN)")
							.contains("found automatically")
							.doesNotContain("INSTAGRAM_DISCOVERY_ACCOUNT_ID");
				})
				.verify();
		assertThat(graphApi.requestsReceived()).isZero();
	}

	@Test
	void aTemporaryErrorIsRetriedThenTheCallFails() {
		queueOurDiscoveryAccount(graphApi);
		for (int attempt = 0; attempt < 4; attempt++) {
			graphApi.enqueue(new MockResponse.Builder().code(500).body("{}").build());
		}

		StepVerifier.create(instagram.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectError(PlatformCallFailedException.class)
				.verify();
		assertThat(graphApi.requestsReceived()).isEqualTo(5);
	}

	@Test
	void instagramsOwnSystemUserTokenIsUsedWhileItWorksAndFacebooksIsNeverSent() throws InterruptedException {
		InstagramPlatform withBoth = platformWith(SYSTEM_USER_TOKEN, FACEBOOK_SYSTEM_USER_TOKEN);
		queueTheNbaPages(graphApi);

		StepVerifier.create(withBoth.harvester().harvest(nbaRequest(List.of()), FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		assertThat(graphApi.requestsReceived()).isEqualTo(3);
		for (int call = 0; call < 3; call++) {
			assertThat(sentWith(graphApi.takeRequest(), SYSTEM_USER_TOKEN)).as("Instagram's token is sent").isTrue();
		}
	}

	@Test
	void withoutInstagramsOwnSystemUserTokenFacebooksIsUsed() throws InterruptedException {
		InstagramPlatform facebookOnly = platformWith(null, FACEBOOK_SYSTEM_USER_TOKEN);
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");

		StepVerifier.create(facebookOnly.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		assertThat(sentWith(graphApi.takeRequest(), FACEBOOK_SYSTEM_USER_TOKEN)).as("Facebook's token is sent")
				.isTrue();
	}

	@Test
	void whenMetaRejectsInstagramsOwnSystemUserTokenTheRestOfTheHarvestUsesFacebooks() throws InterruptedException {
		InstagramPlatform withBoth = platformWith(SYSTEM_USER_TOKEN, FACEBOOK_SYSTEM_USER_TOKEN);
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		queueTheNbaPages(graphApi);

		StepVerifier.create(withBoth.harvester().harvest(nbaRequest(List.of()), FakeRateLimitCounter.unlimited()))
				.assertNext(harvest -> {
					assertThat(harvest.account()).isNotNull();
					assertThat(harvest.posts()).isNotEmpty();
					assertThat(harvest.calls()).hasSize(4);
				})
				.verifyComplete();

		assertThat(sentWith(graphApi.takeRequest(), SYSTEM_USER_TOKEN)).as("Instagram's token is tried first").isTrue();
		for (int call = 0; call < 3; call++) {
			assertThat(sentWith(graphApi.takeRequest(), FACEBOOK_SYSTEM_USER_TOKEN)).as("Facebook's token is sent")
					.isTrue();
		}
	}

	@Test
	void whenMetaRejectsInstagramsOwnSystemUserTokenTheLookupUsesFacebooks() throws InterruptedException {
		InstagramPlatform withBoth = platformWith(SYSTEM_USER_TOKEN, FACEBOOK_SYSTEM_USER_TOKEN);
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		queueOurDiscoveryAccount(graphApi);
		graphApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");

		StepVerifier.create(withBoth.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		assertThat(sentWith(graphApi.takeRequest(), SYSTEM_USER_TOKEN)).as("Instagram's token is tried first").isTrue();
		for (int call = 0; call < 2; call++) {
			assertThat(sentWith(graphApi.takeRequest(), FACEBOOK_SYSTEM_USER_TOKEN)).as("Facebook's token is sent")
					.isTrue();
		}
	}

	@Test
	void whenMetaRejectsBothSystemUserTokensTheLookupIsAFailedSystemCredential() {
		InstagramPlatform withBoth = platformWith(SYSTEM_USER_TOKEN, FACEBOOK_SYSTEM_USER_TOKEN);
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());

		StepVerifier.create(withBoth.lookUpAccountId("@nba", FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(SystemCredentialFailedException.class);
					assertThat(failure.getMessage().contains(SYSTEM_USER_TOKEN)
							|| failure.getMessage().contains(FACEBOOK_SYSTEM_USER_TOKEN)).as("a token is named")
							.isFalse();
				})
				.verify();
		assertThat(graphApi.requestsReceived()).isEqualTo(2);
	}

	private InstagramPlatform platformWith(String instagramToken, String facebookToken) {
		InstagramSettings settings = settingsFor(graphApi.baseUrl(), instagramToken, facebookToken);
		return new InstagramPlatform(settings, InstagramHarvesterContractTest.LOGIN,
				InstagramHarvesterContractTest.webClientFor(settings), Clock.fixed(NOW, ZoneOffset.UTC),
				InstagramHarvesterContractTest.SCHEDULING, InstagramHarvesterContractTest.RETENTION);
	}

	/** Compared as a boolean, so a failure never prints a token. */
	private static boolean sentWith(RecordedRequest request, String token) {
		return ("Bearer " + token).equals(request.getHeaders().get("Authorization"));
	}

	@Test
	void aNameInstagramCannotHaveIsUnknownWithoutAsking() {
		StepVerifier.create(instagram.lookUpAccountId("nba){id},media{id",
				FakeRateLimitCounter.unlimited()))
				.verifyComplete();

		assertThat(graphApi.requestsReceived()).isZero();
	}

	@Test
	void anAuthorizedHandleIsReadByItsAccountIdWithTheOwnersTokenInAHeaderMediaFromTheWindowStartOn()
			throws InterruptedException {
		queueTheOwnersNbaHarvest(graphApi);

		harvest(nbaRequestWithOwnerToken(), FakeRateLimitCounter.unlimited());

		RecordedRequest account = graphApi.takeRequest();
		assertThat(account.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/" + NBA_ACCOUNT);
		assertThat(("Bearer " + OWNER_PAGE_TOKEN).equals(account.getHeaders().get("Authorization")))
				.as("the owner's token is sent in the Authorization header").isTrue();
		assertThat(account.getUrl().toString().contains(OWNER_PAGE_TOKEN)).as("the token is in the URL").isFalse();
		RecordedRequest firstPage = graphApi.takeRequest();
		assertThat(firstPage.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/" + NBA_ACCOUNT + "/media");
		assertThat(firstPage.getUrl().queryParameter("since"))
				.isEqualTo(Long.toString(Instant.parse("2025-12-18T00:00:00Z").getEpochSecond()));
		RecordedRequest secondPage = graphApi.takeRequest();
		assertThat(secondPage.getUrl().queryParameter("after")).isNotBlank();
		RecordedRequest insights = graphApi.takeRequest();
		assertThat(insights.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/18047712345678901/insights");
		assertThat(insights.getUrl().queryParameter("metric")).isEqualTo("views,reach,likes,comments,shares,saved");
		assertThat(insights.getUrl().queryParameter("period")).isEqualTo("lifetime");
	}

	@Test
	void insightsMetaWontGiveForOnePostLeaveThatPostWithPublicDataOnly() {
		graphApi.enqueueRecorded("instagram/owner-account.json");
		graphApi.enqueueRecorded("instagram/owner-media-page-1.json");
		graphApi.enqueueRecorded("instagram/owner-media-page-2.json");
		graphApi.enqueueRecorded("instagram/error-insights-not-available.json", 400, Map.of());
		for (int post = 1; post < 4; post++) {
			graphApi.enqueueRecorded("instagram/media-insights.json");
		}

		Harvest harvest = harvest(nbaRequestWithOwnerToken(), FakeRateLimitCounter.unlimited());

		assertThat(harvest.ownerTokenRejected()).isFalse();
		assertThat(harvest.posts()).filteredOn(post -> post.label() == DataLabel.PRIVATE)
				.extracting(HarvestedPayload::platformPostId)
				.containsExactly("18047712345678902", "18047712345678903", "18047712345678904");
	}

	@Test
	void anOwnersTokenRefusedAtTheInsightsDropsWhatItReadAndStartsOverThroughBusinessDiscovery() {
		graphApi.enqueueRecorded("instagram/owner-account.json");
		graphApi.enqueueRecorded("instagram/owner-media-page-1.json");
		graphApi.enqueueRecorded("instagram/owner-media-page-2.json");
		graphApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		queueTheNbaPages(graphApi);

		Harvest harvest = harvest(nbaRequestWithOwnerToken(), FakeRateLimitCounter.unlimited());

		assertThat(harvest.ownerTokenRejected()).isTrue();
		assertThat(harvest.calls()).hasSize(7);
		assertThat(harvest.allPayloads()).hasSize(5).allSatisfy(payload -> {
			assertThat(payload.endpoint()).isEqualTo("business_discovery");
			assertThat(payload.fetchedWithOwnerToken()).isFalse();
		});
	}

	@Test
	void theSettingsNeverShowTheTokenOrTheAppSecret() {
		String settings = settingsFor(graphApi.baseUrl(), SYSTEM_USER_TOKEN).toString();

		assertThat(settings.contains(SYSTEM_USER_TOKEN)).as("the token is shown").isFalse();
		assertThat(settings.contains(APP_SECRET)).as("the app secret is shown").isFalse();
	}

	private Harvest harvest(HarvestRequest request, FakeRateLimitCounter rateLimit) {
		AtomicReference<Harvest> harvest = new AtomicReference<>();
		StepVerifier.create(instagram.harvester().harvest(request, rateLimit))
				.consumeNextWith(harvest::set)
				.verifyComplete();
		return harvest.get();
	}
}
