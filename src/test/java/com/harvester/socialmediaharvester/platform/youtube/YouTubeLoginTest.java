package com.harvester.socialmediaharvester.platform.youtube;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.MissingPermissionsException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.PlatformUser;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/** Connect YouTube: Google OAuth with the YouTube Data and Analytics scopes, against recorded Google answers. */
class YouTubeLoginTest {

	private static final String CLIENT_ID = "youtube-client-id-for-login-test";
	private static final String CLIENT_SECRET = "youtube-client-secret-for-login-test";
	private static final URI RETURN_ADDRESS = URI.create("http://harvester.test/connect/callback/youtube");
	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
	private static final String REFRESH_TOKEN = "1//refresh-token-for-login-test";
	private static final String FIXTURE_REFRESH_TOKEN = "1//fixture-owner-refresh-token";

	private final PlatformApiStub google = new PlatformApiStub();

	private final YouTubeLogin login = new YouTubeLogin(
			new YouTubeSettings(true, google.baseUrl() + "/youtube/v3", new Secret("api-key"), 14, null,
					YouTubeHarvesterContractTest.CALLS, null),
			loginSettings(google),
			WebClient.builder(), Clock.fixed(NOW, ZoneOffset.UTC));

	static YouTubeLoginSettings loginSettings(PlatformApiStub stub) {
		return new YouTubeLoginSettings(CLIENT_ID, new Secret(CLIENT_SECRET), "https://accounts.google.test/auth",
				stub.baseUrl() + "/google/token", stub.baseUrl() + "/google/userinfo",
				stub.baseUrl() + "/google/revoke");
	}

	@AfterEach
	void stopStub() {
		google.close();
	}

	@Test
	void theConsentPageAsksForTheYouTubeDataAndAnalyticsScopesAndARefreshToken() {
		UriComponents consent = UriComponentsBuilder.fromUri(login.consentPage(RETURN_ADDRESS, "state-123")).build();

		assertThat(consent.getHost()).isEqualTo("accounts.google.test");
		assertThat(consent.getQueryParams().getFirst("client_id")).isEqualTo(CLIENT_ID);
		assertThat(decoded(consent, "redirect_uri")).isEqualTo(RETURN_ADDRESS.toString());
		assertThat(consent.getQueryParams().getFirst("response_type")).isEqualTo("code");
		assertThat(consent.getQueryParams().getFirst("access_type")).isEqualTo("offline");
		assertThat(consent.getQueryParams().getFirst("state")).isEqualTo("state-123");
		assertThat(decoded(consent, "scope").split(" ")).contains(
				"https://www.googleapis.com/auth/youtube.readonly",
				"https://www.googleapis.com/auth/yt-analytics.readonly", "openid", "profile");
	}

	@Test
	void aFinishedLoginBringsTheOwnerTheirTokensAndTheirChannels() throws InterruptedException {
		google.enqueueRecorded("youtube/oauth-token-granted.json");
		google.enqueueRecorded("youtube/oauth-userinfo.json");
		google.enqueueRecorded("youtube/channels-mine.json");

		StepVerifier.create(login.finish("code-from-google", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.assertNext(grant -> {
					assertThat(grant.grantedBy()).isEqualTo(new PlatformUser("110248495921238986420", "Jane Owner"));
					assertThat(grant.accounts()).containsExactly(
							new GrantableAccount("UCWJ2lWNubArHWmf3FIHbfcQ", "@nba"),
							new GrantableAccount("UCoh_z6QB0AGB1oxWufvbDUg", "@nbahistory"));
					assertThat("ya29.fixture-owner-access-token".equals(grant.tokens().accessToken().reveal()))
							.isTrue();
					assertThat("1//fixture-owner-refresh-token".equals(grant.tokens().refreshToken().reveal()))
							.isTrue();
					assertThat(grant.tokens().accessTokenExpiresAt()).isEqualTo(NOW.plusSeconds(3599));
				})
				.verifyComplete();

		RecordedRequest token = google.takeRequest();
		assertThat(token.getUrl().encodedPath()).isEqualTo("/google/token");
		String form = token.getBody().utf8();
		assertThat(form.contains("grant_type=authorization_code")).as("an authorization code grant").isTrue();
		assertThat(form.contains("code=code-from-google")).as("the code is sent").isTrue();
		assertThat(form.contains("client_id=" + CLIENT_ID)).as("the client id is sent").isTrue();
		assertThat(form.contains("client_secret=" + CLIENT_SECRET)).as("the client secret is sent").isTrue();
		RecordedRequest userInfo = google.takeRequest();
		assertThat(userInfo.getUrl().encodedPath()).isEqualTo("/google/userinfo");
		RecordedRequest channels = google.takeRequest();
		assertThat(channels.getUrl().encodedPath()).isEqualTo("/youtube/v3/channels");
		assertThat(channels.getUrl().queryParameter("mine")).isEqualTo("true");
		assertThat("Bearer ya29.fixture-owner-access-token".equals(channels.getHeaders().get("Authorization")))
				.as("the owner's token is sent").isTrue();
	}

	@Test
	void listingTheOwnersChannelsIsChargedAUnitAPage() {
		google.enqueueRecorded("youtube/oauth-token-granted.json");
		google.enqueueRecorded("youtube/oauth-userinfo.json");
		google.enqueueRecorded("youtube/channels-mine.json");
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		StepVerifier.create(login.finish("code-from-google", RETURN_ADDRESS, rateLimit))
				.expectNextCount(1)
				.verifyComplete();

		assertThat(rateLimit.charged()).containsExactly(1);
	}

	@Test
	void theOwnersChannelsAreNotListedWhenTheRateLimitHasNoRoom() {
		google.enqueueRecorded("youtube/oauth-token-granted.json");
		google.enqueueRecorded("youtube/oauth-userinfo.json");

		StepVerifier.create(login.finish("code-from-google", RETURN_ADDRESS, FakeRateLimitCounter.allowing(0)))
				.expectError(PlatformRateLimitReachedException.class)
				.verify();

		assertThat(google.requestsReceived()).as("the token and user info only").isEqualTo(2);
	}

	@Test
	void aLoginWithoutTheAnalyticsPermissionIsRefusedNamingIt() {
		google.enqueueRecorded("youtube/oauth-token-without-analytics.json");
		google.enqueueRecorded("youtube/oauth-revoked.json");

		StepVerifier.create(login.finish("code-from-google", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.isInstanceOfSatisfying(MissingPermissionsException.class, missing -> assertThat(
								missing.missingPermissions()).isEqualTo(
										List.of("View YouTube Analytics reports for your YouTube content"))))
				.verify();
	}

	@Test
	void aLoginWithoutEveryPermissionRevokesTheGrantAtGoogle() throws InterruptedException {
		google.enqueueRecorded("youtube/oauth-token-without-analytics.json");
		google.enqueueRecorded("youtube/oauth-revoked.json");

		StepVerifier.create(login.finish("code-from-google", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectError(MissingPermissionsException.class)
				.verify();

		google.takeRequest();
		RecordedRequest revoke = google.takeRequest();
		assertThat(revoke.getUrl().encodedPath()).isEqualTo("/google/revoke");
		assertThat(revoke.getBody().utf8().contains("token=" + FIXTURE_REFRESH_TOKEN.replace("/", "%2F")))
				.as("the refresh token Google handed over is revoked").isTrue();
	}

	@Test
	void aLoginWithoutEveryPermissionIsRefusedEvenWhenGoogleCannotRevoke() {
		google.enqueueRecorded("youtube/oauth-token-without-analytics.json");
		google.enqueue(new MockResponse.Builder().code(503).build());

		StepVerifier.create(login.finish("code-from-google", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectError(MissingPermissionsException.class)
				.verify();
	}

	@Test
	void revokingSendsTheTokenInTheFormBodyNotTheAddress() throws InterruptedException {
		google.enqueueRecorded("youtube/oauth-revoked.json");

		StepVerifier.create(login.revoke(new Secret(REFRESH_TOKEN))).verifyComplete();

		RecordedRequest revoke = google.takeRequest();
		assertThat(revoke.getMethod()).isEqualTo("POST");
		assertThat(revoke.getUrl().encodedPath()).isEqualTo("/google/revoke");
		assertThat(revoke.getUrl().toString().contains("token")).as("no token in the address").isFalse();
		assertThat(revoke.getBody().utf8().contains("token=" + REFRESH_TOKEN.replace("/", "%2F")))
				.as("the token is sent in the body").isTrue();
	}

	@Test
	void revokingATokenGoogleNoLongerAcceptsIsDone() {
		google.enqueueRecordedError("youtube/oauth-revoke-invalid-token.json", 400);

		StepVerifier.create(login.revoke(new Secret(REFRESH_TOKEN))).verifyComplete();
	}

	@Test
	void aRevocationGoogleCannotAnswerIsAFailedPlatformCallNamingNoToken() {
		google.enqueue(new MockResponse.Builder().code(503).build());

		StepVerifier.create(login.revoke(new Secret(REFRESH_TOKEN)))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(PlatformCallFailedException.class);
					assertThat(failure.toString().contains(REFRESH_TOKEN)).as("the token is not in the message")
							.isFalse();
					assertThat(String.valueOf(failure.getCause()).contains(REFRESH_TOKEN))
							.as("nor in its cause").isFalse();
				})
				.verify();
	}

	@Test
	void aCodeGoogleRefusesIsAFailedPlatformCall() {
		google.enqueue(new MockResponse.Builder().code(400).addHeader("Content-Type", "application/json")
				.body("{\"error\":\"invalid_grant\",\"error_description\":\"Bad Request\"}").build());

		StepVerifier.create(login.finish("used-code", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectError(PlatformCallFailedException.class)
				.verify();
	}

	@Test
	void aRefreshBringsANewAccessTokenFromTheRefreshToken() throws InterruptedException {
		google.enqueueRecorded("youtube/oauth-token-refreshed.json");

		StepVerifier.create(login.refresh(new Secret(REFRESH_TOKEN)))
				.assertNext(tokens -> {
					assertThat("ya29.fixture-owner-refreshed-access-token".equals(tokens.accessToken().reveal()))
							.as("the new access token").isTrue();
					assertThat(tokens.refreshToken()).as("Google keeps the refresh token").isNull();
					assertThat(tokens.accessTokenExpiresAt()).isEqualTo(NOW.plusSeconds(3599));
				})
				.verifyComplete();

		String form = google.takeRequest().getBody().utf8();
		assertThat(form.contains("grant_type=refresh_token")).as("a refresh grant").isTrue();
		assertThat(form.contains("client_id=" + CLIENT_ID)).as("the client id is sent").isTrue();
		assertThat(form.contains("refresh_token=" + REFRESH_TOKEN.replace("/", "%2F"))).as("the refresh token is sent")
				.isTrue();
	}

	@Test
	void aRefreshTokenGoogleRefusesWithInvalidGrantIsARejectedAuthorization() {
		google.enqueueRecordedError("youtube/oauth-token-invalid-grant.json", 400);

		StepVerifier.create(login.refresh(new Secret(REFRESH_TOKEN)))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(AuthorizationRejectedException.class);
					assertThat(failure.getMessage().contains(REFRESH_TOKEN)).as("the token is not in the message")
							.isFalse();
				})
				.verify();
	}

	@Test
	void aRefreshGoogleCannotAnswerIsAFailedPlatformCall() {
		google.enqueue(new MockResponse.Builder().code(503).build());

		StepVerifier.create(login.refresh(new Secret(REFRESH_TOKEN)))
				.expectError(PlatformCallFailedException.class)
				.verify();
	}

	@Test
	void withoutAClientIdConnectingNamesTheClientIdVariable() {
		YouTubeLogin withoutClientId = new YouTubeLogin(
				new YouTubeSettings(true, google.baseUrl() + "/youtube/v3", new Secret("api-key"), 14, null,
						YouTubeHarvesterContractTest.CALLS, null),
				new YouTubeLoginSettings(" ", new Secret(CLIENT_SECRET), "https://accounts.google.test/auth",
						google.baseUrl() + "/google/token", google.baseUrl() + "/google/userinfo",
						google.baseUrl() + "/google/revoke"),
				WebClient.builder(), Clock.fixed(NOW, ZoneOffset.UTC));

		assertThatThrownBy(() -> withoutClientId.consentPage(RETURN_ADDRESS, "state-123"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("GOOGLE_OAUTH_CLIENT_ID");
	}

	@Test
	void withoutAClientSecretFinishingAndRefreshingNameTheVariablesInsteadOfFailingWithoutAMessage() {
		YouTubeLogin withoutClientSecret = new YouTubeLogin(
				new YouTubeSettings(true, google.baseUrl() + "/youtube/v3", new Secret("api-key"), 14, null,
						YouTubeHarvesterContractTest.CALLS, null),
				new YouTubeLoginSettings(CLIENT_ID, null, "https://accounts.google.test/auth",
						google.baseUrl() + "/google/token", google.baseUrl() + "/google/userinfo",
						google.baseUrl() + "/google/revoke"),
				WebClient.builder(), Clock.fixed(NOW, ZoneOffset.UTC));

		StepVerifier.create(withoutClientSecret.finish("code", RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.isInstanceOf(IllegalStateException.class)
						.hasMessageContaining("PLATFORM_SEC_YT_CLIENT_SECRET"))
				.verify();
		StepVerifier.create(withoutClientSecret.refresh(new Secret(REFRESH_TOKEN)))
				.expectError(IllegalStateException.class)
				.verify();
	}

	private static String decoded(UriComponents uri, String name) {
		return URLDecoder.decode(uri.getQueryParams().getFirst(name), StandardCharsets.UTF_8);
	}
}
