package com.harvester.socialmediaharvester.support;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.net.URI;
import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.util.UriComponentsBuilder;

/** An account owner's browser on a Connect Link: keeps the session cookie the app hands out, as a browser would. */
public final class OwnerBrowser {

	private final WebTestClient client;
	private final PlatformApiStub platformApi;
	private final String link;
	private ResponseCookie session;
	private String state;

	public OwnerBrowser(WebTestClient client, PlatformApiStub platformApi, String link) {
		this.client = client;
		this.platformApi = platformApi;
		this.link = link;
		keepSession(client.get().uri(link).exchange().expectStatus().isOk().expectBody().returnResult());
	}

	public String link() {
		return link;
	}

	/** The OAuth state of the login last started. */
	public String state() {
		return state;
	}

	public URI startYouTube() {
		return start("youtube");
	}

	public URI start(String platformKey) {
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
	public String comeBackFromGoogle() {
		platformApi.enqueueRecorded("youtube/oauth-token-granted.json");
		platformApi.enqueueRecorded("youtube/oauth-userinfo.json");
		platformApi.enqueueRecorded("youtube/channels-mine.json");
		return callback("code=code-from-google&state=" + state)
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
	}

	/** Meta sends the owner back after they granted every Instagram permission. */
	public String comeBackFromMetaForInstagram() {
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
	public String comeBackFromMetaForFacebook() {
		platformApi.enqueueRecorded("meta/oauth-access-token.json");
		platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
		platformApi.enqueueRecorded("meta/permissions-facebook-granted.json");
		platformApi.enqueueRecorded("meta/me.json");
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		return callback("facebook", "code=code-from-meta&state=" + state)
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
	}

	public WebTestClient.ResponseSpec callback(String query) {
		return callback("youtube", query);
	}

	public WebTestClient.ResponseSpec callback(String platformKey, String query) {
		return client.get().uri("/connect/callback/" + platformKey + "?" + query)
				.cookie(session.getName(), session.getValue())
				.exchange();
	}

	public String pick(String... channels) {
		return pickOn("youtube", channels);
	}

	public String pickOn(String platformKey, String... accounts) {
		return post(link + "/" + platformKey + "/accounts", accounts)
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
	}

	public WebTestClient.ResponseSpec post(String path, String... channels) {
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
