package com.harvester.socialmediaharvester.platform.facebook;

import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.OWNER_PAGE_TOKEN;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.queueTheOwnersTestPageHarvest;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.testPageRequestWithOwnerToken;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.LOGIN;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.SYSTEM_USER_TOKEN;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.TEST_PAGE;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.TEST_PAGE_POSTS_IN_WINDOW;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.TEST_PAGE_TOKEN;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.platformFor;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.queueTheTestPage;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.queueTheTestPageReadWithItsToken;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.settingsFor;
import static com.harvester.socialmediaharvester.platform.facebook.FacebookHarvesterContractTest.testPageRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.exception.AccountNotCollectableException;
import com.harvester.socialmediaharvester.exception.PlatformAccountNotFoundException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.model.PlatformFlag;
import com.harvester.socialmediaharvester.model.ReportedUsage;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.MetaRateLimitRefusals;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/**
 * What Facebook's Harvester and Handle lookup do beyond the shared contract: which token reads a Page, the
 * public-pages flag, Meta's reported usage and errors, and never showing a token.
 */
class FacebookHarvesterTest {

	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
	private static final String OTHER_PAGE = "100000000000042";

	private final PlatformApiStub graphApi = new PlatformApiStub();
	private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
	private final FacebookPlatform ownPagesOnly = platformFor(graphApi, clock, false);
	private final FacebookPlatform publicPagesToo = platformFor(graphApi, clock, true);

	@AfterEach
	void stopStub() {
		graphApi.close();
	}

	@Test
	void ourOwnPageIsReadWithThePageTokenTheSystemUserHoldsNeverInTheUrl() throws InterruptedException {
		queueTheTestPage(graphApi);

		harvest(ownPagesOnly, testPageRequest(List.of()));

		RecordedRequest ownPages = graphApi.takeRequest();
		assertThat(ownPages.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/me/accounts");
		// Compared as booleans, so a failure never prints a token.
		assertThat(("Bearer " + SYSTEM_USER_TOKEN).equals(ownPages.getHeaders().get("Authorization")))
				.as("our Pages are listed with the System User token").isTrue();
		for (RecordedRequest read : takeRequests(4)) {
			assertThat(("Bearer " + TEST_PAGE_TOKEN).equals(read.getHeaders().get("Authorization")))
					.as(read.getUrl().encodedPath() + " is read with the Page token").isTrue();
			assertThat(read.getUrl().toString().contains(TEST_PAGE_TOKEN)).as("the token is in the URL").isFalse();
			assertThat(read.getUrl().queryParameter("appsecret_proof")).as("the appsecret_proof is sent")
					.isNotBlank();
		}
	}

	@Test
	void theHarvestIsTheSameWhicheverTokenReadsThePage() throws InterruptedException {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		queueTheTestPageReadWithItsToken(graphApi);
		HarvestRequest otherPage = new HarvestRequest(OTHER_PAGE, NOW.minusSeconds(14 * 86_400), List.of(),
				"@otherpage", null);

		Harvest harvest = harvest(publicPagesToo, otherPage);

		assertThat(harvest.posts()).extracting(HarvestedPayload::platformPostId)
				.containsExactlyInAnyOrderElementsOf(TEST_PAGE_POSTS_IN_WINDOW);
		graphApi.takeRequest();
		for (RecordedRequest read : takeRequests(4)) {
			assertThat(("Bearer " + SYSTEM_USER_TOKEN).equals(read.getHeaders().get("Authorization")))
					.as("a Page we don't own is read with the System User token").isTrue();
		}
	}

	@Test
	void readsTheFeedSinceTheWindowStartAndTheReelsWithoutPagingPastTheWindow() throws InterruptedException {
		queueTheTestPage(graphApi);

		harvest(ownPagesOnly, testPageRequest(List.of()));

		List<RecordedRequest> requests = takeRequests(5);
		assertThat(requests).extracting(request -> request.getUrl().encodedPath()).containsExactly(
				"/facebook-graph/v27.0/me/accounts", "/facebook-graph/v27.0/" + TEST_PAGE,
				"/facebook-graph/v27.0/" + TEST_PAGE + "/feed", "/facebook-graph/v27.0/" + TEST_PAGE + "/feed",
				"/facebook-graph/v27.0/" + TEST_PAGE + "/video_reels");
		assertThat(requests.get(2).getUrl().queryParameter("since"))
				.isEqualTo(Long.toString(NOW.minusSeconds(14 * 86_400).getEpochSecond()));
		assertThat(requests.get(3).getUrl().queryParameter("after")).isEqualTo("QVFIUjFlZAEJ1N0ZAfYWZAhZA2Vy");
		assertThat(requests.get(2).getUrl().queryParameter("fields"))
				.contains("reactions.summary(total_count).limit(0)")
				.contains("reactions.type(LOVE).summary(total_count).limit(0).as(reactions_love)")
				.contains("shares");
		assertThat(requests.get(4).getUrl().queryParameter("fields"))
				.contains("likes.summary(total_count).limit(0)")
				.contains("comments.summary(true).limit(0)")
				.doesNotContain("reactions");
	}

	@Test
	void aReelTheFeedAlsoListsIsHarvestedOnceAsTheReelAndIsNotGone() {
		String reelsPagePost = TEST_PAGE + "_122100000000000010";
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		graphApi.enqueueRecorded("facebook/page.json");
		graphApi.enqueueRecorded("facebook/feed-page-1.json",
				answer -> answer.replace(TEST_PAGE + "_122100000000000002", reelsPagePost));
		graphApi.enqueueRecorded("facebook/feed-page-2.json");
		graphApi.enqueueRecorded("facebook/reels-page-1.json");

		Harvest harvest = harvest(ownPagesOnly, testPageRequest(List.of(reelsPagePost)));

		assertThat(harvest.posts()).extracting(HarvestedPayload::platformPostId)
				.doesNotContain(reelsPagePost)
				.containsOnlyOnce("1234567890123401");
		assertThat(harvest.gone()).isEmpty();
	}

	@Test
	void anAuthorizedPageIsReadWithTheOwnersPageTokenInTheHeaderAndItsPostsLifetimeInsightsAsked()
			throws InterruptedException {
		queueTheOwnersTestPageHarvest(graphApi);

		harvest(ownPagesOnly, testPageRequestWithOwnerToken());

		List<RecordedRequest> requests = takeRequests(4 + TEST_PAGE_POSTS_IN_WINDOW.size());
		assertThat(requests.get(0).getUrl().encodedPath()).as("no System User call for the Page token")
				.isEqualTo("/facebook-graph/v27.0/" + TEST_PAGE);
		for (RecordedRequest read : requests) {
			// Compared as booleans, so a failure never prints a token.
			assertThat(("Bearer " + OWNER_PAGE_TOKEN).equals(read.getHeaders().get("Authorization")))
					.as(read.getUrl().encodedPath() + " is read with the owner's Page token").isTrue();
			assertThat(read.getUrl().toString().contains(OWNER_PAGE_TOKEN)).as("the token is in the URL").isFalse();
		}
		List<RecordedRequest> insights = requests.subList(4, requests.size());
		assertThat(insights).extracting(request -> request.getUrl().encodedPath()).containsExactly(
				"/facebook-graph/v27.0/109876543210987_122100000000000003/insights",
				"/facebook-graph/v27.0/109876543210987_122100000000000002/insights",
				"/facebook-graph/v27.0/109876543210987_122100000000000001/insights",
				"/facebook-graph/v27.0/109876543210987_122099999999999999/insights",
				"/facebook-graph/v27.0/109876543210987_122100000000000010/insights");
		assertThat(insights.get(0).getUrl().queryParameter("metric"))
				.isEqualTo("post_media_view,post_total_media_view_unique");
		assertThat(insights.get(0).getUrl().queryParameter("period")).isEqualTo("lifetime");
	}

	@Test
	void insightsMetaWontGiveForOnePostLeaveThatPostWithoutPrivateData() {
		queueTheTestPageReadWithItsToken(graphApi);
		graphApi.enqueueRecorded("facebook/error-insights-not-available.json", 400, Map.of());
		for (int post = 1; post < TEST_PAGE_POSTS_IN_WINDOW.size(); post++) {
			graphApi.enqueueRecorded("facebook/post-insights.json");
		}

		Harvest harvest = harvest(ownPagesOnly, testPageRequestWithOwnerToken());

		assertThat(harvest.ownerTokenRejected()).isFalse();
		assertThat(harvest.posts()).filteredOn(payload -> payload.label() == DataLabel.PRIVATE)
				.extracting(HarvestedPayload::platformPostId)
				.hasSize(TEST_PAGE_POSTS_IN_WINDOW.size() - 1)
				.doesNotContain("109876543210987_122100000000000003");
	}

	@Test
	void theAccountPayloadIsThePageAndNoPayloadHoldsAToken() {
		queueTheTestPage(graphApi);

		Harvest harvest = harvest(ownPagesOnly, testPageRequest(List.of()));

		assertThat(harvest.account().content()).contains("\"followers_count\":1842");
		assertThat(harvest.allPayloads()).allSatisfy(payload -> assertThat(
				payload.content().contains("access_token")).as("a payload holds a token").isFalse());
	}

	@Test
	void aPageWeDoNotOwnIsRefusedWhileThePublicPagesFlagIsOff() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		HarvestRequest otherPage = new HarvestRequest(OTHER_PAGE, NOW, List.of(), "@otherpage", null);

		StepVerifier.create(ownPagesOnly.harvester().harvest(otherPage, FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(AccountNotCollectableException.class)
						.hasMessageContaining("facebook.public-pages-enabled is off"))
				.verify();
		assertThat(graphApi.requestsReceived()).isEqualTo(1);
	}

	@Test
	void addingAPageWeDoNotOwnIsRefusedWhileThePublicPagesFlagIsOff() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");

		StepVerifier.create(ownPagesOnly.lookUpAccountId("https://www.facebook.com/someoneelsespage",
				FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(AccountNotCollectableException.class)
						.hasMessageContaining("Only our own Facebook Pages"))
				.verify();
		assertThat(graphApi.requestsReceived()).as("nothing asked about the other Page").isEqualTo(1);
	}

	@Test
	void ourOwnPageIsFoundByItsIdOrItsAddressToo() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		graphApi.enqueueRecorded("facebook/me-accounts.json");

		StepVerifier.create(ownPagesOnly.lookUpAccountId(TEST_PAGE,
				FakeRateLimitCounter.unlimited()))
				.expectNext(TEST_PAGE).verifyComplete();
		StepVerifier.create(ownPagesOnly.lookUpAccountId("facebook.com/HarvesterTestPage/",
				FakeRateLimitCounter.unlimited()))
				.expectNext(TEST_PAGE).verifyComplete();
	}

	@Test
	void theFlagIsShownWithItsState() {
		assertThat(ownPagesOnly.flags()).extracting(PlatformFlag::setting, PlatformFlag::on)
				.containsExactly(tuple("facebook.public-pages-enabled", false));
		assertThat(publicPagesToo.flags()).extracting(PlatformFlag::on).containsExactly(true);
	}

	@Test
	void passesTheHighestShareMetaReportedForTheAppOrThePageOn() {
		graphApi.enqueueRecorded("facebook/me-accounts.json", 200,
				Map.of("X-App-Usage", "{\"call_count\":3,\"total_time\":12,\"total_cputime\":4}"));
		graphApi.enqueueRecorded("facebook/page.json", 200, Map.of("X-Business-Use-Case-Usage",
				"{\"109876543210987\":[{\"type\":\"pages\",\"call_count\":9,\"total_cputime\":2,\"total_time\":5,"
						+ "\"estimated_time_to_regain_access\":0}]}"));
		graphApi.enqueueRecorded("facebook/feed-page-1.json");
		graphApi.enqueueRecorded("facebook/feed-page-2.json");
		graphApi.enqueueRecorded("facebook/reels-page-1.json");
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		harvest(ownPagesOnly, testPageRequest(List.of()), rateLimit);

		assertThat(rateLimit.reportedUsages())
				.containsExactly(new ReportedUsage(3, 12, 4), new ReportedUsage(9, 5, 2));
	}

	@Test
	void metasApplicationRequestLimitEndsThePartialHarvestAndPausesTheRateLimit() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		graphApi.enqueueRecorded("facebook/page.json");
		graphApi.enqueueRecorded("facebook/error-application-request-limit.json", 403, Map.of());
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		Harvest harvest = harvest(ownPagesOnly, testPageRequest(List.of("1234567890123401")), rateLimit);

		assertThat(harvest.stoppedAtRateLimit()).isTrue();
		assertThat(harvest.account()).isNotNull();
		assertThat(harvest.gone()).as("a stopped listing says nothing is gone").isEmpty();
		assertThat(rateLimit.limitReachedReports()).isEqualTo(1);
		assertThat(harvest.calls()).as("the refused call counts").hasSize(3);
		assertThat(graphApi.requestsReceived()).as("a refusal is not retried").isEqualTo(3);
	}

	@Test
	void anotherRateLimitRefusalEndsThePartialHarvestWithoutPausingAndTheRefusedCallStillCounts() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		graphApi.enqueueRecorded("facebook/page.json");
		MetaRateLimitRefusals.enqueue(graphApi, MetaRateLimitRefusals.USER_REQUEST_LIMIT);
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		Harvest harvest = harvest(ownPagesOnly, testPageRequest(List.of("1234567890123401")), rateLimit);

		assertThat(harvest.stoppedAtRateLimit()).isTrue();
		assertThat(harvest.account()).isNotNull();
		assertThat(rateLimit.limitReachedReports()).as("one user's Rate Limit pauses nothing").isZero();
		assertThat(harvest.calls()).as("the refused call counts").hasSize(3);
		assertThat(graphApi.requestsReceived()).isEqualTo(3);
	}

	@Test
	void aPageMetaNoLongerKnowsIsALastingProblemWithTheHandle() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		graphApi.enqueueRecorded("facebook/error-page-not-found.json", 400, Map.of());

		StepVerifier.create(ownPagesOnly.harvester().harvest(testPageRequest(List.of()),
				FakeRateLimitCounter.unlimited()))
				.expectError(PlatformAccountNotFoundException.class)
				.verify();
	}

	@Test
	void aRefusedSystemUserTokenIsAFailedSystemCredentialThatNeverShowsTheToken() {
		graphApi.enqueueRecorded("facebook/error-invalid-access-token.json", 400, Map.of());

		StepVerifier.create(ownPagesOnly.lookUpAccountId("@harvestertestpage", FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(SystemCredentialFailedException.class);
					assertThat(failure.getMessage()).contains("PLATFORM_SEC_FB_SYSTEM_USER_TOKEN");
					assertThat(failure.getMessage().contains(SYSTEM_USER_TOKEN)).as("the token is named").isFalse();
					assertThat(failure.getMessage())
							.contains("error code 190: Invalid OAuth access token - Cannot parse access token");
				})
				.verify();
	}

	@Test
	void anotherRefusalSaysWhatMetaSaidAboutIt() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		graphApi.enqueueRecorded("facebook/page.json");
		graphApi.enqueue(metaError(400, """
				{"error": {"message": "(#100) Invalid parameter", "type": "OAuthException", "code": 100,
				 "error_subcode": 1234, "fbtrace_id": "AbC123dEf456"}}"""));

		StepVerifier.create(ownPagesOnly.harvester().harvest(testPageRequest(List.of()),
				FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isExactlyInstanceOf(PlatformCallFailedException.class);
					assertThat(failure.getCause()).hasMessage("Graph API answered 400 with error code 100, subcode "
							+ "1234, type OAuthException, fbtrace_id AbC123dEf456: (#100) Invalid parameter");
				})
				.verify();
	}

	@Test
	void metasMessageIsLeftOutWhenItCouldHoldAToken() {
		graphApi.enqueueRecorded("facebook/me-accounts.json");
		graphApi.enqueueRecorded("facebook/page.json");
		graphApi.enqueue(metaError(400, """
				{"error": {"message": "Malformed access_token %s", "type": "OAuthException", "code": 100,
				 "fbtrace_id": "AbC123dEf456"}}""".formatted(TEST_PAGE_TOKEN)));

		StepVerifier.create(ownPagesOnly.harvester().harvest(testPageRequest(List.of()),
				FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					String said = failure + " " + failure.getCause();
					assertThat(said).contains("error code 100").contains("fbtrace_id AbC123dEf456");
					assertThat(said.contains(TEST_PAGE_TOKEN)).as("the token is shown").isFalse();
					assertThat(said.contains("Malformed")).as("Meta's message is kept").isFalse();
				})
				.verify();
	}

	private static MockResponse metaError(int status, String body) {
		return new MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body)
				.build();
	}

	@Test
	void aMissingSystemUserTokenIsAFailedSystemCredentialWithoutAsking() {
		FacebookSettings settings = settingsFor(graphApi.baseUrl(), "", false);
		FacebookPlatform withoutToken = new FacebookPlatform(settings, LOGIN,
				FacebookHarvesterContractTest.webClientFor(settings), clock,
				FacebookHarvesterContractTest.SCHEDULING, FacebookHarvesterContractTest.RETENTION);

		StepVerifier.create(withoutToken.lookUpAccountId("@harvestertestpage", FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(SystemCredentialFailedException.class)
						.hasMessageContaining("PLATFORM_SEC_FB_SYSTEM_USER_TOKEN"))
				.verify();
		assertThat(graphApi.requestsReceived()).isZero();
	}

	@Test
	void aNameNoPageCanHaveIsUnknownWithoutAsking() {
		StepVerifier.create(publicPagesToo.lookUpAccountId("page?fields=access_token",
				FakeRateLimitCounter.unlimited()))
				.verifyComplete();

		assertThat(graphApi.requestsReceived()).isZero();
	}

	@Test
	void theSettingsNeverShowTheTokenOrTheAppSecret() {
		String settings = settingsFor(graphApi.baseUrl(), SYSTEM_USER_TOKEN, false).toString();

		assertThat(settings.contains(SYSTEM_USER_TOKEN)).as("the token is shown").isFalse();
		assertThat(settings.contains(FacebookHarvesterContractTest.APP_SECRET)).as("the app secret is shown")
				.isFalse();
	}

	private List<RecordedRequest> takeRequests(int count) throws InterruptedException {
		List<RecordedRequest> requests = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			requests.add(graphApi.takeRequest());
		}
		return requests;
	}

	private Harvest harvest(FacebookPlatform platform, HarvestRequest request) {
		return harvest(platform, request, FakeRateLimitCounter.unlimited());
	}

	private Harvest harvest(FacebookPlatform platform, HarvestRequest request, FakeRateLimitCounter rateLimit) {
		AtomicReference<Harvest> harvest = new AtomicReference<>();
		StepVerifier.create(platform.harvester().harvest(request, rateLimit))
				.consumeNextWith(harvest::set)
				.verifyComplete();
		return harvest.get();
	}
}
