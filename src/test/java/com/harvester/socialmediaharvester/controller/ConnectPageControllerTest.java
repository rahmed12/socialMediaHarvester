package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static com.harvester.socialmediaharvester.controller.ConnectLinkControllerTest.createLinkBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.platform.facebook.FacebookLoginSettings;
import com.harvester.socialmediaharvester.platform.instagram.InstagramLoginSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeLoginSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.security.TokenEncryptor;
import com.harvester.socialmediaharvester.service.AlertService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.AuthorizationRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * An account owner, not a user of the app, opens a Connect Link, uses Connect YouTube (Google OAuth, stubbed) or
 * Connect Instagram (Meta's login, stubbed) and picks accounts; each pick becomes an Authorization the team then sees
 * on the Handle.
 */
@AppTest
class ConnectPageControllerTest {

	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String HISTORY_CHANNEL = "UCoh_z6QB0AGB1oxWufvbDUg";
	private static final String ACCESS_TOKEN = "ya29.fixture-owner-access-token";
	private static final String REFRESH_TOKEN = "1//fixture-owner-refresh-token";
	private static final String INSTAGRAM_NBA = "17841401441775531";
	private static final String NBA_PAGE_TOKEN = "EAAfixture-page-token-of-nba";
	private static final String FACEBOOK_TEST_PAGE = "109876543210987";
	private static final String TEST_PAGE_TOKEN = "page-token-for-harvester-test-page";

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	ConnectProperties connect;

	@Autowired
	YouTubeLoginSettings youTubeLogin;

	@Autowired
	InstagramLoginSettings instagramLogin;

	@Autowired
	FacebookLoginSettings facebookLogin;

	@Autowired
	AuthorizationRows authorizationRows;

	@Autowired
	TokenEncryptor encryptor;

	@Autowired
	AlertService alerts;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Test
	void theLinkOffersConnectYouTubeAsAFormCarryingTheCsrfToken() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));

		String page = client.get().uri(link).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Connect YouTube")
				.contains("action=\"" + link + "/youtube\"")
				.containsPattern("<input type=\"hidden\" name=\"_csrf\" value=\"[^\"<>]+\">");
	}

	@Test
	void connectYouTubeSendsTheOwnerToGoogleWithTheYouTubeScopes() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));

		URI consent = owner.startYouTube();

		assertThat(consent.getHost()).isEqualTo("accounts.google.test");
		MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(consent).build().getQueryParams();
		assertThat(query.getFirst("client_id")).isEqualTo(youTubeLogin.clientId());
		assertThat(decoded(query.getFirst("redirect_uri")))
				.isEqualTo(connect.publicUrl() + "/connect/callback/youtube");
		assertThat(decoded(query.getFirst("scope"))).contains("https://www.googleapis.com/auth/youtube.readonly",
				"https://www.googleapis.com/auth/yt-analytics.readonly");
	}

	@Test
	void eachPickedChannelBecomesAnActiveAuthorizationAndUnpickedOnesStoreNothing() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, brand));
		owner.startYouTube();
		clock.advance(Duration.ofMinutes(5));

		String pick = owner.comeBackFromGoogle();
		assertThat(pick).contains("@nba").contains("@nbahistory").contains("Jane Owner");
		String done = owner.pick(NBA_CHANNEL);

		assertThat(done).contains("YouTube accounts connected").contains("@nba").doesNotContain("@nbahistory");
		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].name").isEqualTo("@nba")
				.jsonPath("$[0].platformAccountId").isEqualTo(NBA_CHANNEL)
				.jsonPath("$[0].brandId").isEqualTo(brand)
				.jsonPath("$[0].authorized").isEqualTo(true);
		admin.get().uri("/api/handles/{id}/authorizations", onlyHandleId(admin)).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedByUserId").isEqualTo("110248495921238986420")
				.jsonPath("$[0].grantedByName").isEqualTo("Jane Owner")
				.jsonPath("$[0].grantedAt").isEqualTo("2026-01-01T00:05:00Z")
				.jsonPath("$[0].keptUnderAnotherBrand").isEqualTo(false);
		admin.get().uri("/api/brands").exchange()
				.expectBody().jsonPath("$[0].platforms[0].authorized").isEqualTo(1);
	}

	@Test
	void tokensAreStoredAesGcmEncrypted() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();
		owner.pick(NBA_CHANNEL);

		StepVerifier.create(authorizationRows.tokensOfHandle(onlyHandleId(admin)).map(List::getFirst))
				.assertNext(stored -> {
					assertThat(new String(stored.accessToken(), StandardCharsets.ISO_8859_1).contains(ACCESS_TOKEN))
							.isFalse();
					assertThat(new String(stored.refreshToken(), StandardCharsets.ISO_8859_1).contains(REFRESH_TOKEN))
							.isFalse();
					assertThat(ACCESS_TOKEN.equals(encryptor.decrypt(stored.accessToken()).reveal())).isTrue();
					assertThat(REFRESH_TOKEN.equals(encryptor.decrypt(stored.refreshToken()).reveal())).isTrue();
				})
				.verifyComplete();
	}

	@Test
	void aMissingPermissionIsRefusedWithAPleaseGrantMessageAndStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		platformApi.enqueueRecorded("youtube/oauth-token-without-analytics.json");
		platformApi.enqueueRecorded("youtube/oauth-revoked.json");

		String page = owner.callback("code=code-from-google&state=" + owner.state)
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
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.MANUAL)
				.charge(youTubeSettings.rateLimit().dailyCap())
				.block();
		platformApi.enqueueRecorded("youtube/oauth-token-granted.json");
		platformApi.enqueueRecorded("youtube/oauth-userinfo.json");

		String page = owner.callback("code=code-from-google&state=" + owner.state)
				.expectStatus().isEqualTo(503)
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("YouTube has reached its limit for today").contains("Try again");
		assertThat(platformApi.requestsReceived()).as("the token and user info only").isEqualTo(2);
	}

	@Test
	void aChannelTrackedUnderAnotherBrandKeepsItsBrandAndStaffSeeANotice() {
		WebTestClient admin = admin();
		long nba = addBrand(admin, "NBA");
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		admin.post().uri("/api/brands/{id}/handles", nba).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange().expectStatus().isCreated();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "Basketball")));
		owner.startYouTube();
		owner.comeBackFromGoogle();

		owner.pick(NBA_CHANNEL);

		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].brandName").isEqualTo("NBA")
				.jsonPath("$[0].authorized").isEqualTo(true);
		admin.get().uri("/api/handles/{id}/authorizations", onlyHandleId(admin)).exchange()
				.expectBody()
				.jsonPath("$[0].keptUnderAnotherBrand").isEqualTo(true)
				.jsonPath("$[0].linkBrandName").isEqualTo("Basketball");
	}

	@Test
	void aNewGrantReplacesTheActiveAuthorizationWipingItsTokensAndDeletingNothing() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));
		OwnerBrowser first = new OwnerBrowser(link);
		first.startYouTube();
		first.comeBackFromGoogle();
		first.pick(NBA_CHANNEL);
		clock.advance(Duration.ofMinutes(10));
		OwnerBrowser second = new OwnerBrowser(link);
		second.startYouTube();
		second.comeBackFromGoogle();

		second.pick(NBA_CHANNEL);

		long handle = onlyHandleId(admin);
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedAt").isEqualTo("2026-01-01T00:10:00Z")
				.jsonPath("$[1].state").isEqualTo("REPLACED")
				.jsonPath("$[1].endedAt").isEqualTo("2026-01-01T00:10:00Z");
		StepVerifier.create(authorizationRows.tokensOfHandle(handle))
				.assertNext(stored -> {
					assertThat(stored.get(0).state()).isEqualTo("REPLACED");
					assertThat(stored.get(0).accessToken() == null && stored.get(0).refreshToken() == null)
							.as("the Replaced Authorization's tokens are wiped").isTrue();
					assertThat(stored.get(1).accessToken() != null).isTrue();
				})
				.verifyComplete();
	}

	@Test
	void aGrantOnAHandleWhoseAuthorizationExpiredReconnectsItAndClosesItsAlert() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));
		OwnerBrowser first = new OwnerBrowser(link);
		first.startYouTube();
		first.comeBackFromGoogle();
		first.pick(NBA_CHANNEL);
		long handle = onlyHandleId(admin);
		long expired = authorizationIdsOfHandle(admin, handle).getFirst();
		authorizationRows.expire(expired, TestClock.START);
		alerts.check().block();
		clock.advance(Duration.ofDays(3));
		OwnerBrowser reconnect = new OwnerBrowser(linkPath(admin, addBrand(admin, "Basketball")));
		reconnect.startYouTube();
		reconnect.comeBackFromGoogle();

		reconnect.pick(NBA_CHANNEL);

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[1].id").isEqualTo(expired)
				.jsonPath("$[1].state").isEqualTo("REPLACED")
				.jsonPath("$[1].endedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[1].revokesAt").doesNotExist();
		StepVerifier.create(authorizationRows.tokensOfHandle(handle).map(List::getFirst))
				.assertNext(replaced -> assertThat(replaced.accessToken() == null && replaced.refreshToken() == null)
						.as("the Replaced Authorization's tokens are wiped").isTrue())
				.verifyComplete();
		admin.get().uri("/api/handles/{id}", handle).exchange()
				.expectBody().jsonPath("$.authorization").isEqualTo("AUTHORIZED");
		alerts.check().block();
		admin.get().uri("/api/alerts").exchange()
				.expectBody()
				.jsonPath("$[?(@.kind == 'EXPIRED_AUTHORIZATION')].state").isEqualTo("CLOSED");
	}

	@Test
	void pickingNothingStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();

		assertThat(owner.pick()).contains("Nothing was connected");
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void aCallbackWhoseStateDoesNotMatchIsRefused() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();

		owner.callback("code=code-from-google&state=forged").expectStatus().isBadRequest();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void anOwnerWhoDeclinesAtGoogleIsToldNothingWasConnected() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();

		String page = owner.callback("error=access_denied&state=" + owner.state)
				.expectStatus().isBadRequest()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("You did not grant access, so nothing was connected.");
	}

	@Test
	void aLinkThatExpiresDuringTheLoginConnectsNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.startYouTube();
		owner.comeBackFromGoogle();
		clock.advance(Duration.ofHours(1));

		owner.post(owner.link + "/youtube/accounts", NBA_CHANNEL).expectStatus().isNotFound();
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void theLinkOffersConnectInstagramAsItsOwnOption() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));

		String page = client.get().uri(link).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Connect Instagram").contains("action=\"" + link + "/instagram\"")
				.contains("Connect YouTube");
	}

	@Test
	void connectInstagramSendsTheOwnerToMetasLoginDialogWithTheInstagramPermissions() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));

		URI consent = owner.start("instagram");

		assertThat(consent.getHost()).isEqualTo("www.facebook.test");
		MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(consent).build().getQueryParams();
		assertThat(query.getFirst("client_id")).isEqualTo(instagramLogin.appId());
		assertThat(decoded(query.getFirst("redirect_uri")))
				.isEqualTo(connect.publicUrl() + "/connect/callback/instagram");
		assertThat(decoded(query.getFirst("scope"))).contains("instagram_basic", "instagram_manage_insights");
	}

	@Test
	void eachPickedInstagramAccountBecomesAnAuthorizationHoldingItsPageTokenAndNotTheUserToken() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, brand));
		owner.start("instagram");

		String pick = owner.comeBackFromMetaForInstagram();
		assertThat(pick).contains("@nba").contains("@nbahistory").contains("Jane Owner")
				.doesNotContain("NBA Store");
		String done = owner.pickOn("instagram", INSTAGRAM_NBA);

		assertThat(done).contains("Instagram accounts connected").contains("@nba").doesNotContain("@nbahistory");
		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].platform").isEqualTo("instagram")
				.jsonPath("$[0].name").isEqualTo("@nba")
				.jsonPath("$[0].platformAccountId").isEqualTo(INSTAGRAM_NBA)
				.jsonPath("$[0].authorized").isEqualTo(true);
		long handle = onlyHandleId(admin);
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedByUserId").isEqualTo("10161234567890123")
				.jsonPath("$[0].grantedByName").isEqualTo("Jane Owner");
		StepVerifier.create(authorizationRows.tokensOfHandle(handle).map(List::getFirst))
				.assertNext(stored -> {
					assertThat(NBA_PAGE_TOKEN.equals(encryptor.decrypt(stored.accessToken()).reveal()))
							.as("the Authorization holds the Page token").isTrue();
					assertThat(stored.refreshToken() == null).as("no refresh token, and never the user token").isTrue();
				})
				.verifyComplete();
	}

	@Test
	void reconnectingAMetaHandleWipesTheTokenItsDisconnectKept() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));
		OwnerBrowser first = new OwnerBrowser(link);
		first.start("instagram");
		first.comeBackFromMetaForInstagram();
		first.pickOn("instagram", INSTAGRAM_NBA);
		long handle = onlyHandleId(admin);
		long disconnected = authorizationIdsOfHandle(admin, handle).getFirst();
		admin.post().uri("/api/authorizations/{id}/disconnection", disconnected).exchange()
				.expectStatus().isNoContent();
		clock.advance(Duration.ofMinutes(10));
		OwnerBrowser reconnect = new OwnerBrowser(link);
		reconnect.start("instagram");
		reconnect.comeBackFromMetaForInstagram();

		reconnect.pickOn("instagram", INSTAGRAM_NBA);

		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[1].id").isEqualTo(disconnected)
				.jsonPath("$[1].state").isEqualTo("REVOKED")
				.jsonPath("$[1].revokedAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$[1].canTurnBackOn").isEqualTo(false);
		StepVerifier.create(authorizationRows.tokensOfHandle(handle))
				.assertNext(stored -> {
					assertThat(stored.get(0).accessToken() == null && stored.get(0).refreshToken() == null)
							.as("the old Authorization's kept token is wiped").isTrue();
					assertThat(stored.get(1).accessToken() != null).as("the new one holds the new token").isTrue();
				})
				.verifyComplete();
	}

	@Test
	void anInstagramLoginWithoutTheInsightsPermissionIsRefusedAndStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "NBA")));
		owner.start("instagram");
		platformApi.enqueueRecorded("meta/oauth-access-token.json");
		platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
		platformApi.enqueueRecorded("meta/permissions-instagram-without-insights.json");

		String page = owner.callback("instagram", "code=code-from-meta&state=" + owner.state)
				.expectStatus().isBadRequest()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Please grant these permissions")
				.contains("View insights of the Instagram account connected to your Page");
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void theLinkOffersConnectFacebookAsItsOwnOption() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "Harvester"));

		String page = client.get().uri(link).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Connect Facebook").contains("action=\"" + link + "/facebook\"")
				.contains("Connect Instagram").contains("Connect YouTube");
	}

	@Test
	void connectFacebookSendsTheOwnerToMetasLoginDialogWithThePagePermissions() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "Harvester")));

		URI consent = owner.start("facebook");

		assertThat(consent.getHost()).isEqualTo("www.facebook.test");
		MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(consent).build().getQueryParams();
		assertThat(query.getFirst("client_id")).isEqualTo(facebookLogin.appId());
		assertThat(decoded(query.getFirst("redirect_uri")))
				.isEqualTo(connect.publicUrl() + "/connect/callback/facebook");
		assertThat(decoded(query.getFirst("scope"))).contains("pages_show_list", "pages_read_engagement",
				"read_insights").doesNotContain("instagram");
	}

	@Test
	void eachPickedFacebookPageBecomesAnAuthorizationHoldingItsPageTokenAndNotTheUserToken() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "Harvester");
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, brand));
		owner.start("facebook");

		String pick = owner.comeBackFromMetaForFacebook();
		assertThat(pick).contains("@harvestertestpage").contains("Harvester Second Page").contains("Jane Owner");
		String done = owner.pickOn("facebook", FACEBOOK_TEST_PAGE);

		assertThat(done).contains("Facebook accounts connected").contains("@harvestertestpage")
				.doesNotContain("Harvester Second Page");
		admin.get().uri("/api/handles").exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].platform").isEqualTo("facebook")
				.jsonPath("$[0].name").isEqualTo("@harvestertestpage")
				.jsonPath("$[0].platformAccountId").isEqualTo(FACEBOOK_TEST_PAGE)
				.jsonPath("$[0].authorized").isEqualTo(true);
		long handle = onlyHandleId(admin);
		admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody()
				.jsonPath("$[0].state").isEqualTo("ACTIVE")
				.jsonPath("$[0].grantedByUserId").isEqualTo("10161234567890123")
				.jsonPath("$[0].grantedByName").isEqualTo("Jane Owner");
		StepVerifier.create(authorizationRows.tokensOfHandle(handle).map(List::getFirst))
				.assertNext(stored -> {
					assertThat(TEST_PAGE_TOKEN.equals(encryptor.decrypt(stored.accessToken()).reveal()))
							.as("the Authorization holds the Page token").isTrue();
					assertThat(stored.refreshToken() == null).as("no refresh token, and never the user token").isTrue();
				})
				.verifyComplete();
	}

	@Test
	void aFacebookLoginWithoutTheInsightsPermissionIsRefusedAndStoresNothing() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(linkPath(admin, addBrand(admin, "Harvester")));
		owner.start("facebook");
		platformApi.enqueueRecorded("meta/oauth-access-token.json");
		platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
		platformApi.enqueueRecorded("meta/permissions-facebook-without-insights.json");

		String page = owner.callback("facebook", "code=code-from-meta&state=" + owner.state)
				.expectStatus().isBadRequest()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(page).contains("Please grant these permissions")
				.contains("Read Insights of your Page and its posts");
		admin.get().uri("/api/handles").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}

	private static String linkPath(WebTestClient admin, long brand) {
		return (String) createLinkBody(admin, brand).get("path");
	}

	private static long onlyHandleId(WebTestClient admin) {
		List<?> handles = admin.get().uri("/api/handles").exchange()
				.expectBody(List.class).returnResult().getResponseBody();
		return ((Number) ((Map<?, ?>) handles.getFirst()).get("id")).longValue();
	}

	private static List<Long> authorizationIdsOfHandle(WebTestClient admin, long handle) {
		List<?> authorizations = admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody(List.class).returnResult().getResponseBody();
		return authorizations.stream().map(item -> ((Number) ((Map<?, ?>) item).get("id")).longValue()).toList();
	}

	private static String decoded(String value) {
		return URLDecoder.decode(value, StandardCharsets.UTF_8);
	}

	/** The owner's browser: keeps the session cookie the app hands out, as a browser would. */
	private final class OwnerBrowser {

		final String link;
		private ResponseCookie session;
		String state;

		OwnerBrowser(String link) {
			this.link = link;
			keepSession(client.get().uri(link).exchange().expectStatus().isOk().expectBody().returnResult());
		}

		URI startYouTube() {
			return start("youtube");
		}

		URI start(String platformKey) {
			EntityExchangeResult<byte[]> started = client.mutateWith(csrf()).post().uri(link + "/" + platformKey)
					.cookie(session.getName(), session.getValue())
					.exchange()
					.expectStatus().isSeeOther()
					.expectBody().returnResult();
			keepSession(started);
			URI consent = started.getResponseHeaders().getLocation();
			state = UriComponentsBuilder.fromUri(consent).build().getQueryParams().getFirst("state");
			return consent;
		}

		/** Google sends the owner back after they granted everything; the stub answers as Google would. */
		String comeBackFromGoogle() {
			platformApi.enqueueRecorded("youtube/oauth-token-granted.json");
			platformApi.enqueueRecorded("youtube/oauth-userinfo.json");
			platformApi.enqueueRecorded("youtube/channels-mine.json");
			return callback("code=code-from-google&state=" + state)
					.expectStatus().isOk()
					.expectBody(String.class).returnResult().getResponseBody();
		}

		/** Meta sends the owner back after they granted every Instagram permission. */
		String comeBackFromMetaForInstagram() {
			platformApi.enqueueRecorded("meta/oauth-access-token.json");
			platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
			platformApi.enqueueRecorded("meta/permissions-instagram-granted.json");
			platformApi.enqueueRecorded("meta/me.json");
			platformApi.enqueueRecorded("instagram/me-accounts-with-instagram.json");
			return callback("instagram", "code=code-from-meta&state=" + state)
					.expectStatus().isOk()
					.expectBody(String.class).returnResult().getResponseBody();
		}

		/** Meta sends the owner back after they granted every Facebook Page permission. */
		String comeBackFromMetaForFacebook() {
			platformApi.enqueueRecorded("meta/oauth-access-token.json");
			platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
			platformApi.enqueueRecorded("meta/permissions-facebook-granted.json");
			platformApi.enqueueRecorded("meta/me.json");
			platformApi.enqueueRecorded("facebook/me-accounts.json");
			return callback("facebook", "code=code-from-meta&state=" + state)
					.expectStatus().isOk()
					.expectBody(String.class).returnResult().getResponseBody();
		}

		WebTestClient.ResponseSpec callback(String query) {
			return callback("youtube", query);
		}

		WebTestClient.ResponseSpec callback(String platformKey, String query) {
			return client.get().uri("/connect/callback/" + platformKey + "?" + query)
					.cookie(session.getName(), session.getValue())
					.exchange();
		}

		String pick(String... channels) {
			return pickOn("youtube", channels);
		}

		String pickOn(String platformKey, String... accounts) {
			return post(link + "/" + platformKey + "/accounts", accounts)
					.expectStatus().isOk()
					.expectBody(String.class).returnResult().getResponseBody();
		}

		WebTestClient.ResponseSpec post(String path, String... channels) {
			MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
			form.put("account", List.of(channels));
			return client.mutateWith(csrf()).post().uri(path)
					.cookie(session.getName(), session.getValue())
					.contentType(MediaType.APPLICATION_FORM_URLENCODED)
					.body(BodyInserters.fromFormData(form))
					.exchange();
		}

		private void keepSession(EntityExchangeResult<?> result) {
			ResponseCookie renewed = result.getResponseCookies().getFirst("SESSION");
			if (renewed != null) {
				session = renewed;
			}
		}
	}
}
