package com.harvester.socialmediaharvester.platform.instagram;

import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.APP_SECRET;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.LOGIN;
import static com.harvester.socialmediaharvester.platform.instagram.InstagramHarvesterContractTest.META_APP_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.exception.MissingPermissionsException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.PlatformUser;
import com.harvester.socialmediaharvester.model.ReportedUsage;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.MetaRateLimitRefusals;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/**
 * Connect Instagram: Facebook Login for Business through the shared Meta login, then the Instagram accounts linked to
 * the owner's Pages, against Meta answers transcribed from its documentation (not recorded).
 */
class InstagramLoginTest {

	private static final URI RETURN_ADDRESS = URI.create("http://harvester.test/connect/callback/instagram");
	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
	private static final String SHORT_LIVED_USER_TOKEN = "EAAfixture-owner-short-lived-user-token";
	private static final String LONG_LIVED_USER_TOKEN = "EAAfixture-owner-long-lived-user-token";
	private static final String NBA_PAGE_TOKEN = "EAAfixture-page-token-of-nba";
	private static final String HISTORY_PAGE_TOKEN = "EAAfixture-page-token-of-nba-history";

	private final PlatformApiStub meta = new PlatformApiStub();
	private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
	private final PlatformLogin login =
			InstagramHarvesterContractTest.platformFor(meta, clock).platformLogin().orElseThrow();

	@AfterEach
	void stopStub() {
		meta.close();
	}

	@Test
	void theConsentPageIsMetasLoginDialogAskingForTheInstagramPermissions() {
		UriComponents consent = UriComponentsBuilder.fromUri(login.consentPage(RETURN_ADDRESS, "state-123")).build();

		assertThat(consent.getHost()).isEqualTo("www.facebook.test");
		assertThat(consent.getPath()).isEqualTo("/v27.0/dialog/oauth");
		assertThat(consent.getQueryParams().getFirst("client_id")).isEqualTo(META_APP_ID);
		assertThat(decoded(consent, "redirect_uri")).isEqualTo(RETURN_ADDRESS.toString());
		assertThat(consent.getQueryParams().getFirst("response_type")).isEqualTo("code");
		assertThat(consent.getQueryParams().getFirst("state")).isEqualTo("state-123");
		assertThat(decoded(consent, "scope").split(",")).containsExactlyInAnyOrder("instagram_basic",
				"instagram_manage_insights", "pages_show_list", "pages_read_engagement");
	}

	@Test
	void withALoginConfigurationTheConsentPageNamesItInsteadOfThePermissions() {
		InstagramSettings settings = InstagramHarvesterContractTest.settingsFor(meta.baseUrl(), "system-user-token");
		PlatformLogin businessLogin = new InstagramPlatform(settings,
				new InstagramLoginSettings(META_APP_ID, "1234567890123456", LOGIN.consentPageUrl()),
				InstagramHarvesterContractTest.webClientFor(settings), clock, InstagramHarvesterContractTest.SCHEDULING,
				InstagramHarvesterContractTest.RETENTION).platformLogin().orElseThrow();

		UriComponents consent =
				UriComponentsBuilder.fromUri(businessLogin.consentPage(RETURN_ADDRESS, "state-123")).build();

		assertThat(consent.getQueryParams().getFirst("config_id")).isEqualTo("1234567890123456");
		assertThat(consent.getQueryParams().getFirst("scope")).isNull();
	}

	@Test
	void aFinishedLoginOffersTheInstagramAccountsLinkedToTheOwnersPagesEachWithItsPageToken() {
		queueAGrantWith("meta/permissions-instagram-granted.json");
		meta.enqueueRecorded("instagram/me-accounts-with-instagram.json");

		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.assertNext(grant -> {
					assertThat(grant.grantedBy()).isEqualTo(new PlatformUser("10161234567890123", "Jane Owner"));
					assertThat(grant.accounts()).extracting(GrantableAccount::accountId, GrantableAccount::name)
							.containsExactly(tuple("17841401441775531", "@nba"),
									tuple("17841401441775532", "@nbahistory"));
					assertThat(pageTokenIs(grant, "17841401441775531", NBA_PAGE_TOKEN)).isTrue();
					assertThat(pageTokenIs(grant, "17841401441775532", HISTORY_PAGE_TOKEN)).isTrue();
					assertThat(grant.account("17841401441775531").orElseThrow().tokens().refreshToken()).isNull();
					assertThat(grant.tokens()).as("the owner's user token is not kept").isNull();
					assertThat(grant.toString().contains(NBA_PAGE_TOKEN) || grant.toString().contains(
							LONG_LIVED_USER_TOKEN)).as("the grant shows a token").isFalse();
				})
				.verifyComplete();
	}

	@Test
	void theCodeIsExchangedInPostBodiesForALongLivedUserTokenWhichReadsThePermissionsAndPages()
			throws InterruptedException {
		queueAGrantWith("meta/permissions-instagram-granted.json");
		meta.enqueueRecorded("instagram/me-accounts-with-instagram.json");

		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS,
				FakeRateLimitCounter.unlimited()))
				.expectNextCount(1).verifyComplete();

		RecordedRequest code = meta.takeRequest();
		assertThat(code.getMethod()).isEqualTo("POST");
		assertThat(code.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/oauth/access_token");
		String codeForm = code.getBody().utf8();
		assertThat(codeForm.contains("code=code-from-meta")).as("the code is sent").isTrue();
		assertThat(codeForm.contains("client_id=" + META_APP_ID)).as("the app id is sent").isTrue();
		assertThat(codeForm.contains("client_secret=" + APP_SECRET)).as("the app secret is sent in the body").isTrue();
		assertThat(code.getUrl().toString().contains(APP_SECRET)).as("the app secret is in the URL").isFalse();
		RecordedRequest exchange = meta.takeRequest();
		String exchangeForm = exchange.getBody().utf8();
		assertThat(exchangeForm.contains("grant_type=fb_exchange_token")).as("a token exchange").isTrue();
		assertThat(exchangeForm.contains("fb_exchange_token=" + SHORT_LIVED_USER_TOKEN)).isTrue();
		RecordedRequest permissions = meta.takeRequest();
		assertThat(permissions.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/me/permissions");
		assertThat(("Bearer " + LONG_LIVED_USER_TOKEN).equals(permissions.getHeaders().get("Authorization")))
				.as("the long-lived user token is sent").isTrue();
		assertThat(meta.takeRequest().getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/me");
		RecordedRequest pages = meta.takeRequest();
		assertThat(pages.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/me/accounts");
		assertThat(pages.getUrl().queryParameter("fields"))
				.contains("access_token", "instagram_business_account{id,username}");
	}

	@Test
	void aLoginWithoutTheInsightsPermissionIsRefusedNamingItAndListsNoPages() {
		queueAGrantWith("meta/permissions-instagram-without-insights.json");

		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.isInstanceOfSatisfying(MissingPermissionsException.class, missing -> assertThat(
								missing.missingPermissions()).isEqualTo(
										List.of("View insights of the Instagram account connected to your Page"))))
				.verify();
		assertThat(meta.requestsReceived()).isEqualTo(3);
	}

	@Test
	void aCodeMetaRefusesFailsTheLoginWithoutShowingTheAppSecret() {
		meta.enqueueRecorded("meta/error-code-expired.json", 400, Map.of());

		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(PlatformCallFailedException.class);
					assertThat(String.valueOf(failure.getMessage()).contains(APP_SECRET)).isFalse();
					assertThat(String.valueOf(failure.getCause()).contains(APP_SECRET)).isFalse();
				})
				.verify();
	}

	@Test
	void revokingAMetaAuthorizationAsksMetaNothing() {
		StepVerifier.create(login.revoke(new Secret(NBA_PAGE_TOKEN))).verifyComplete();

		assertThat(meta.requestsReceived()).isZero();
	}

	@Test
	void aDisconnectKeepsThePageTokenWhichOneChargedCallChecksMetaStillAccepts() throws InterruptedException {
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();
		meta.enqueueRecorded("facebook/page.json");

		assertThat(login.keepsTokenOnDisconnect()).isTrue();
		StepVerifier.create(login.stillAccepts(new Secret(NBA_PAGE_TOKEN), rateLimit))
				.expectNext(true).verifyComplete();

		assertThat(rateLimit.charged()).containsExactly(1);
		RecordedRequest check = meta.takeRequest();
		assertThat(check.getUrl().encodedPath()).isEqualTo("/facebook-graph/v27.0/me");
		assertThat(("Bearer " + NBA_PAGE_TOKEN).equals(check.getHeaders().get("Authorization"))).isTrue();
	}

	@Test
	void aPageTokenMetaCallsInvalidIsNotAcceptedAndOtherRefusalsFail() {
		meta.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		StepVerifier.create(login.stillAccepts(new Secret(NBA_PAGE_TOKEN), FakeRateLimitCounter.unlimited()))
				.expectNext(false).verifyComplete();

		meta.enqueueRecorded("meta/error-code-expired.json", 400, Map.of());
		StepVerifier.create(login.stillAccepts(new Secret(NBA_PAGE_TOKEN), FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(PlatformCallFailedException.class);
					assertThat(String.valueOf(failure.getMessage()).contains(NBA_PAGE_TOKEN)).isFalse();
				})
				.verify();
	}

	@Test
	void checkingAKeptTokenMetaRefusesForItsAppRateLimitSaysTheRateLimitIsReachedAndPausesIt() {
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();
		MetaRateLimitRefusals.enqueue(meta, MetaRateLimitRefusals.APPLICATION_REQUEST_LIMIT);

		StepVerifier.create(login.stillAccepts(new Secret(NBA_PAGE_TOKEN), rateLimit))
				.expectError(PlatformRateLimitReachedException.class)
				.verify();

		assertThat(rateLimit.limitReachedReports()).isEqualTo(1);
	}

	@ParameterizedTest(name = "refused at call {0}")
	@ValueSource(ints = { 1, 2, 3, 4, 5 })
	void aLoginMetaRefusesForItsAppRateLimitAtAnyCallSaysTheRateLimitIsReachedAndPausesIt(int refusedCall) {
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();
		queueAGrantRefusedAt(refusedCall, MetaRateLimitRefusals.APPLICATION_REQUEST_LIMIT);

		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS, rateLimit))
				.expectError(PlatformRateLimitReachedException.class)
				.verify();

		assertThat(rateLimit.limitReachedReports()).isEqualTo(1);
		assertThat(rateLimit.charged()).as("every call up to the refused one is charged").hasSize(refusedCall);
		assertThat(meta.requestsReceived()).as("no call after the refusal").isEqualTo(refusedCall);
	}

	@ParameterizedTest(name = "code {0}")
	@ValueSource(ints = { MetaRateLimitRefusals.USER_REQUEST_LIMIT,
		MetaRateLimitRefusals.INSTAGRAM_BUSINESS_USE_CASE_LIMIT })
	void aLoginMetaRefusesForAnotherRateLimitSaysTheRateLimitIsReachedWithoutPausingIt(int code) {
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();
		queueAGrantRefusedAt(1, code);

		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS, rateLimit))
				.expectError(PlatformRateLimitReachedException.class)
				.verify();

		assertThat(rateLimit.limitReachedReports()).isZero();
	}

	@Test
	void theCodeExchangesAreChargedAndPassMetasReportedUsageOn() {
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();
		meta.enqueueRecorded("meta/oauth-access-token.json", 200,
				Map.of("X-App-Usage", "{\"call_count\":2,\"total_time\":3,\"total_cputime\":1}"));
		meta.enqueueRecorded("meta/oauth-long-lived-token.json", 200,
				Map.of("X-App-Usage", "{\"call_count\":4,\"total_time\":5,\"total_cputime\":2}"));
		meta.enqueueRecorded("meta/permissions-instagram-granted.json");
		meta.enqueueRecorded("meta/me.json");
		meta.enqueueRecorded("instagram/me-accounts-with-instagram.json");

		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS, rateLimit))
				.expectNextCount(1).verifyComplete();

		assertThat(rateLimit.charged()).as("both exchanges, the permissions, me and the Pages").hasSize(5);
		assertThat(rateLimit.reportedUsages()).containsExactly(new ReportedUsage(2, 3, 1), new ReportedUsage(4, 5, 2));
	}

	@Test
	void aLoginTheCounterHasNoRoomForMakesNoCall() {
		StepVerifier.create(login.finish("code-from-meta", RETURN_ADDRESS, FakeRateLimitCounter.allowing(0)))
				.expectError(PlatformRateLimitReachedException.class)
				.verify();

		assertThat(meta.requestsReceived()).isZero();
	}

	@Test
	void withoutTheMetaAppTheLoginNamesTheVariablesToSet() {
		InstagramSettings settings = InstagramHarvesterContractTest.settingsFor(meta.baseUrl(), "system-user-token");
		PlatformLogin unconfigured = new InstagramPlatform(settings,
				new InstagramLoginSettings("", null, LOGIN.consentPageUrl()),
				InstagramHarvesterContractTest.webClientFor(settings), clock,
				InstagramHarvesterContractTest.SCHEDULING, InstagramHarvesterContractTest.RETENTION)
				.platformLogin().orElseThrow();

		assertThatThrownBy(() -> unconfigured.consentPage(RETURN_ADDRESS, "state"))
				.hasMessageContaining("META_APP_ID");
		StepVerifier.create(unconfigured.finish("code", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure).hasMessageContaining("META_APP_ID"))
				.verify();
		assertThat(meta.requestsReceived()).isZero();
	}

	@Test
	void theLoginSettingsNeverShowTheAppSecret() {
		assertThat(InstagramHarvesterContractTest.settingsFor(meta.baseUrl(), "token").toString().contains(APP_SECRET))
				.isFalse();
	}

	/** The five calls of a granted login, Meta refusing call {@code refusedCall} with this Rate Limit code. */
	private void queueAGrantRefusedAt(int refusedCall, int code) {
		List<String> grant = List.of("meta/oauth-access-token.json", "meta/oauth-long-lived-token.json",
				"meta/permissions-instagram-granted.json", "meta/me.json", "instagram/me-accounts-with-instagram.json");
		grant.subList(0, refusedCall - 1).forEach(meta::enqueueRecorded);
		MetaRateLimitRefusals.enqueue(meta, code);
	}

	private void queueAGrantWith(String permissions) {
		meta.enqueueRecorded("meta/oauth-access-token.json");
		meta.enqueueRecorded("meta/oauth-long-lived-token.json");
		meta.enqueueRecorded(permissions);
		meta.enqueueRecorded("meta/me.json");
	}

	private static boolean pageTokenIs(PlatformGrant grant, String accountId, String token) {
		return token.equals(grant.account(accountId).orElseThrow().tokens().accessToken().reveal());
	}

	private static String decoded(UriComponents uri, String parameter) {
		return URLDecoder.decode(uri.getQueryParams().getFirst(parameter), StandardCharsets.UTF_8);
	}
}
