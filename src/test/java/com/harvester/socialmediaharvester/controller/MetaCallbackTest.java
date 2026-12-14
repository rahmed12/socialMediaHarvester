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

import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.exception.InvalidSignedRequestException;
import com.harvester.socialmediaharvester.platform.instagram.InstagramSettings;
import com.harvester.socialmediaharvester.service.PurgeService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.FrontendPage;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.MetaSignedRequests;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Meta's signed callbacks: deauthorize revokes; a Data Deletion Request purges all read with the person's tokens,
 * Public Data too, but keeps System Credential data, logged with the code its status page shows.
 */
@AppTest
class MetaCallbackTest {

	/** The Meta user {@link AuthorizationRows#authorize} records as who granted an Authorization. */
	private static final String OWNER = "110248495921238986420";
	private static final String SOMEONE_ELSE = "220000000000000000001";
	private static final String BUZZER_BEATER = "18047712345678901";
	private static final String PAGE_TOKEN = "owner-page-token-for-meta-callback-test";

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	CollectedRows collectedRows;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PurgeService purges;

	@Autowired
	InstagramSettings instagram;

	@Autowired
	ConnectProperties connect;

	@Autowired
	TestClock clock;

	private WebTestClient admin;

	@Test
	void aDeauthorizeCallbackRevokesThePersonsMetaAuthorizationsAndWipesTheirTokens() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long brand = addBrand(admin, "NBA");
		long nba = instagramHandle(brand, "nba", "17841401441775531");
		long wnba = instagramHandle(brand, "wnba", "17841401441775599");
		long youTube = HandleControllerTest.addYouTubeHandle(admin, platformApi, brand, "@NBA");
		authorizationRows.authorize(nba, PAGE_TOKEN, null, null);
		authorizationRows.grantedBy(authorizationRows.authorize(wnba, PAGE_TOKEN, null, null), SOMEONE_ELSE);
		authorizationRows.authorize(youTube, "youtube-access", "youtube-refresh", TestClock.START.plusSeconds(3600));
		platformApi.reset();

		post("/api/meta/deauthorize", signedAbout(OWNER)).expectStatus().isOk();

		StepVerifier.create(stateOf(nba))
				.assertNext(state -> assertThat(state).isEqualTo("REVOKED"))
				.verifyComplete();
		StepVerifier.create(tokensWiped(nba))
				.assertNext(wiped -> assertThat(wiped).isTrue())
				.verifyComplete();
		StepVerifier.create(stateOf(wnba))
				.assertNext(state -> assertThat(state).as("another person's grant").isEqualTo("ACTIVE"))
				.verifyComplete();
		StepVerifier.create(stateOf(youTube))
				.assertNext(state -> assertThat(state).as("Google's Authorization, though the user id matches")
						.isEqualTo("ACTIVE"))
				.verifyComplete();
		assertThat(platformApi.requestsReceived()).as("Meta is not asked to revoke anything").isZero();
	}

	@Test
	void unsignedOrWronglySignedCallbacksAreRejectedAndChangeNothing() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long nba = instagramHandle(addBrand(admin, "NBA"), "nba", "17841401441775531");
		authorizationRows.authorize(nba, PAGE_TOKEN, null, null);
		String wronglySigned = MetaSignedRequests.aboutUser(OWNER, "not-our-app-secret");

		for (String path : List.of("/api/meta/deauthorize", "/api/meta/data-deletion")) {
			post(path, wronglySigned).expectStatus().isBadRequest()
					.expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
					.expectBody().jsonPath("$.detail").isEqualTo("The request is not signed by Meta for this app");
			client.post().uri(path).contentType(MediaType.APPLICATION_FORM_URLENCODED).exchange()
					.expectStatus().isBadRequest();
		}

		StepVerifier.create(stateOf(nba))
				.assertNext(state -> assertThat(state).isEqualTo("ACTIVE"))
				.verifyComplete();
		String refusal = post("/api/meta/data-deletion", wronglySigned)
				.expectBody(String.class).returnResult().getResponseBody();
		assertThat(refusal.contains(instagram.appSecret().reveal())).as("the app secret stays out").isFalse();
		assertThat(new InvalidSignedRequestException().getMessage().contains(wronglySigned)).isFalse();
	}

	@Test
	void aDataDeletionRequestRevokesThePersonsAuthorizationsAndAnswersWithACodeAndStatusUrl() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long nba = instagramHandle(addBrand(admin, "NBA"), "nba", "17841401441775531");
		authorizationRows.authorize(nba, PAGE_TOKEN, null, null);

		Map<?, ?> answer = post("/api/meta/data-deletion", signedAbout(OWNER)).expectStatus().isOk()
				.expectHeader().contentType(MediaType.APPLICATION_JSON)
				.expectBody(Map.class).returnResult().getResponseBody();

		String code = (String) answer.get("confirmation_code");
		assertThat(code).matches("[A-Za-z0-9_-]{16,}");
		assertThat(answer.get("url")).isEqualTo(connect.publicUrl() + "/data-deletion/" + code);
		StepVerifier.create(stateOf(nba))
				.assertNext(state -> assertThat(state).isEqualTo("REVOKED"))
				.verifyComplete();
		StepVerifier.create(tokensWiped(nba))
				.assertNext(wiped -> assertThat(wiped).isTrue())
				.verifyComplete();
		status(code).jsonPath("$.confirmationCode").isEqualTo(code)
				.jsonPath("$.requestedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$.completedAt").isEmpty();
	}

	@Test
	void theNextPurgeDeletesEverythingReadWithThePersonsTokenAndLogsTheCode() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long nba = instagramHandle(addBrand(admin, "NBA"), "nba", "17841401441775531");
		authorizationRows.authorize(nba, PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();
		long run = manualRuns.run(admin, nba).id();
		String code = (String) post("/api/meta/data-deletion", signedAbout(OWNER)).expectStatus().isOk()
				.expectBody(Map.class).returnResult().getResponseBody().get("confirmation_code");

		clock.setInstant(TestClock.START.plus(Duration.ofDays(1)));
		StepVerifier.create(purges.runIfDue()).expectNextCount(1).verifyComplete();

		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows).as("Public and Private, all read with the owner's token")
						.isEmpty())
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/posts", nba).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(0);
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				// One entry per Meta Platform, Facebook's deleting nothing here; newest first.
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].platform")
				.isEqualTo(List.of("instagram", "facebook"))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].scope")
				.isEqualTo(List.of("PERSONS_AUTHORIZATIONS", "PERSONS_AUTHORIZATIONS"))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].confirmationCode").isEqualTo(List.of(code, code))
				// 4 Posts, each with a Public and a Private snapshot and payload; the account's payload and snapshot.
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].posts").isEqualTo(List.of(4, 0))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].metricSnapshots").isEqualTo(List.of(8, 0))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].rawPayloads").isEqualTo(List.of(9, 0))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].handleSnapshots").isEqualTo(List.of(1, 0))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].requestedAt")
				.isEqualTo(List.of("2026-01-01T00:00:00Z", "2026-01-01T00:00:00Z"));
		status(code).jsonPath("$.completedAt").isNotEmpty();
	}

	@Test
	void whatTheSystemCredentialCollectedStaysWithItsPosts() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long nba = instagramHandle(addBrand(admin, "NBA"), "nba", "17841401441775531");
		platformApi.enqueueRecorded("instagram/business-discovery-page-1.json");
		platformApi.enqueueRecorded("instagram/business-discovery-page-2.json");
		long publicRun = manualRuns.run(admin, nba).id();
		authorizationRows.authorize(nba, PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();
		long ownersRun = manualRuns.run(admin, nba).id();
		post("/api/meta/data-deletion", signedAbout(OWNER)).expectStatus().isOk();

		clock.setInstant(TestClock.START.plus(Duration.ofDays(1)));
		StepVerifier.create(purges.runIfDue()).expectNextCount(1).verifyComplete();

		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(ownersRun))
				.assertNext(rows -> assertThat(rows).isEmpty())
				.verifyComplete();
		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(publicRun))
				.assertNext(rows -> assertThat(rows).hasSize(5)
						.allSatisfy(payload -> assertThat(payload).endsWith(" authorization=null")))
				.verifyComplete();
		StepVerifier.create(collectedRows.labelledMetricSnapshotsOfPost(BUZZER_BEATER))
				.assertNext(rows -> assertThat(rows).singleElement().asString()
						.startsWith("run=" + publicRun + " PUBLIC ").endsWith(" authorization=null"))
				.verifyComplete();
		admin.get().uri("/api/handles/{id}/posts", nba).exchange()
				.expectBody().jsonPath("$.length()").isEqualTo(4);
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].posts").isEqualTo(List.of(0, 0))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].metricSnapshots").isEqualTo(List.of(8, 0))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].rawPayloads").isEqualTo(List.of(9, 0))
				.jsonPath("$[?(@.reason == 'DATA_DELETION_REQUEST')].handleSnapshots").isEqualTo(List.of(1, 0));
	}

	@Test
	void aLaterGrantByTheSamePersonIsNotPurgedForAnEarlierRequest() {
		admin = signIn.asFirstAdmin().mutateWith(csrf());
		long nba = instagramHandle(addBrand(admin, "NBA"), "nba", "17841401441775531");
		authorizationRows.authorize(nba, PAGE_TOKEN, null, null);
		post("/api/meta/data-deletion", signedAbout(OWNER)).expectStatus().isOk();
		long reconnected = authorizationRows.authorize(nba, PAGE_TOKEN, null, null);
		queueTheOwnersHarvest();
		long run = manualRuns.run(admin, nba).id();

		clock.setInstant(TestClock.START.plus(Duration.ofDays(1)));
		StepVerifier.create(purges.runIfDue()).expectNextCount(1).verifyComplete();

		StepVerifier.create(collectedRows.authorizationsOfRawPayloads(run))
				.assertNext(rows -> assertThat(rows)
						.filteredOn(payload -> payload.startsWith("PRIVATE")).hasSize(4)
						.allSatisfy(payload -> assertThat(payload).endsWith(" authorization=" + reconnected)))
				.verifyComplete();
	}

	@Test
	void anUnknownConfirmationCodeHasNoStatus() {
		client.get().uri("/api/data-deletion/{code}", "no-such-code").exchange()
				.expectStatus().isNotFound()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("No deletion request has this confirmation code");
	}

	@Test
	void theStatusPageIsTheFrontendForAnyoneWithTheCode() {
		client.get().uri("/data-deletion/{code}", "any-code").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
	}

	private WebTestClient.ResponseSpec post(String path, String signedRequest) {
		return client.post().uri(path)
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(BodyInserters.fromFormData("signed_request", signedRequest))
				.exchange();
	}

	private String signedAbout(String metaUser) {
		return MetaSignedRequests.aboutUser(metaUser, instagram.appSecret().reveal());
	}

	/** Public, as Meta's status page URL is: no one signs in to read it. */
	private WebTestClient.BodyContentSpec status(String code) {
		return client.get().uri("/api/data-deletion/{code}", code).exchange()
				.expectStatus().isOk()
				.expectBody();
	}

	private Mono<String> stateOf(long handle) {
		return authorizationRows.tokensOfHandle(handle).map(stored -> stored.getFirst().state());
	}

	private Mono<Boolean> tokensWiped(long handle) {
		return authorizationRows.tokensOfHandle(handle).map(List::getFirst)
				.map(tokens -> tokens.accessToken() == null && tokens.refreshToken() == null);
	}

	private long instagramHandle(long brand, String username, String accountId) {
		platformApi.enqueueRecorded("instagram/business-discovery-lookup-known.json",
				recording -> recording.replace("17841401441775531", accountId)
						.replace("\"nba\"", '"' + username + '"'));
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", brand)
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "instagram", "name", "@" + username)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		platformApi.reset();
		return ((Number) added.get("id")).longValue();
	}

	private void queueTheOwnersHarvest() {
		platformApi.enqueueRecorded("instagram/owner-account.json");
		platformApi.enqueueRecorded("instagram/owner-media-page-1.json");
		platformApi.enqueueRecorded("instagram/owner-media-page-2.json");
		for (int post = 0; post < 4; post++) {
			platformApi.enqueueRecorded("instagram/media-insights.json");
		}
	}
}
