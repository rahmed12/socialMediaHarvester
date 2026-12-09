package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static com.harvester.socialmediaharvester.controller.ConnectLinkControllerTest.linkPath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.platform.facebook.FacebookLoginSettings;
import com.harvester.socialmediaharvester.platform.instagram.InstagramLoginSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeLoginSettings;
import com.harvester.socialmediaharvester.support.AppTest;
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
