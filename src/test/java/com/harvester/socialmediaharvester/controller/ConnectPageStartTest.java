package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.ConnectLinkControllerTest.linkPath;
import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.platform.facebook.FacebookLoginSettings;
import com.harvester.socialmediaharvester.platform.instagram.InstagramLoginSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeLoginSettings;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.FrontendPage;
import com.harvester.socialmediaharvester.support.OwnerBrowser;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;

/**
 * An account owner opens a Connect Link and starts a login with YouTube, Instagram or Facebook (stubbed):
 * the link offers each Platform, and each sends the owner to its login with the right permissions.
 */
@AppTest
class ConnectPageStartTest {

	@Autowired
	WebTestClient client;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	ConnectProperties connect;

	@Autowired
	YouTubeLoginSettings youTubeLogin;

	@Autowired
	InstagramLoginSettings instagramLogin;

	@Autowired
	FacebookLoginSettings facebookLogin;

	@Test
	void theLinksPageIsTheFrontendForAnyoneWithTheLink() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));

		for (String path : List.of(link, OwnerBrowser.ACCOUNTS_PAGE, OwnerBrowser.DONE_PAGE,
				OwnerBrowser.PROBLEM_PAGE)) {
			client.get().uri(path).accept(MediaType.TEXT_HTML).exchange()
					.expectStatus().isOk()
					.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
					.expectBody(String.class).value(page -> assertThat(page).contains(FrontendPage.ROOT));
		}
	}

	@Test
	void theLinkOffersConnectYouTubeToAnyoneWithTheLink() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));

		owner.offer()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.brandName").isEqualTo("NBA")
				.jsonPath("$.platforms[?(@.key == 'youtube')].name").isEqualTo(List.of("YouTube"));
	}

	@Test
	void anUnknownLinkOffersNothingAndSaysWhy() {
		client.get().uri("/api/connect/{token}", "no-such-link").exchange()
				.expectStatus().isNotFound()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("This Connect Link has expired or was cancelled. "
						+ "Ask the person who sent it for a new one");
	}

	@Test
	void connectingNeedsTheCsrfToken() {
		WebTestClient admin = admin();
		String link = linkPath(admin, addBrand(admin, "NBA"));

		client.post().uri("/api" + link + "/youtube").exchange().expectStatus().isForbidden();
		client.post().uri("/api/connect/accounts").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("accountIds", List.of())).exchange().expectStatus().isForbidden();
	}

	@Test
	void anUnknownPlatformCannotBeConnected() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));

		owner.startRequest("no-such-platform")
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("There is no Platform with this key");
	}

	@Test
	void theAccountPickWithoutAFinishedPlatformLoginSaysToOpenTheLinkAgain() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));

		owner.accounts()
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("This sign-in does not belong to a Connect Link opened "
						+ "in this browser. Open your Connect Link again");
		owner.pickRequest("any-account").expectStatus().isBadRequest();
	}

	@Test
	void connectYouTubeSendsTheOwnerToGoogleWithTheYouTubeScopes() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));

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
	void theLinkOffersConnectInstagramAsItsOwnOption() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));

		owner.offer().expectBody()
				.jsonPath("$.platforms[?(@.key == 'instagram')].name").isEqualTo(List.of("Instagram"))
				.jsonPath("$.platforms[?(@.key == 'youtube')].name").isEqualTo(List.of("YouTube"));
	}

	@Test
	void connectInstagramSendsTheOwnerToMetasLoginDialogWithTheInstagramPermissions() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "NBA")));

		URI consent = owner.start("instagram");

		assertThat(consent.getHost()).isEqualTo("www.facebook.test");
		MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(consent).build().getQueryParams();
		assertThat(query.getFirst("client_id")).isEqualTo(instagramLogin.appId());
		assertThat(decoded(query.getFirst("redirect_uri")))
				.isEqualTo(connect.publicUrl() + "/connect/callback/instagram");
		assertThat(decoded(query.getFirst("scope"))).contains("instagram_basic", "instagram_manage_insights");
	}

	@Test
	void theLinkOffersConnectFacebookAsItsOwnOption() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "Harvester")));

		owner.offer().expectBody()
				.jsonPath("$.platforms[?(@.key == 'facebook')].name").isEqualTo(List.of("Facebook"))
				.jsonPath("$.platforms.length()").isEqualTo(3);
	}

	@Test
	void connectFacebookSendsTheOwnerToMetasLoginDialogWithThePagePermissions() {
		WebTestClient admin = admin();
		OwnerBrowser owner = new OwnerBrowser(client, platformApi, linkPath(admin, addBrand(admin, "Harvester")));

		URI consent = owner.start("facebook");

		assertThat(consent.getHost()).isEqualTo("www.facebook.test");
		MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(consent).build().getQueryParams();
		assertThat(query.getFirst("client_id")).isEqualTo(facebookLogin.appId());
		assertThat(decoded(query.getFirst("redirect_uri")))
				.isEqualTo(connect.publicUrl() + "/connect/callback/facebook");
		assertThat(decoded(query.getFirst("scope"))).contains("pages_show_list", "pages_read_engagement",
				"read_insights").doesNotContain("instagram");
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}

	private static String decoded(String value) {
		return URLDecoder.decode(value, StandardCharsets.UTF_8);
	}
}
