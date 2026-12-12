package com.harvester.socialmediaharvester.support;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * An account owner's browser on a Connect Link, doing what the frontend's Connect screens do: it keeps the session
 * cookie the app hands out, as a browser would, and follows the server's redirects back from the Platform.
 */
public final class OwnerBrowser {

	/** Where the server sends the owner back from the Platform: the account pick, or what went wrong. */
	public static final String ACCOUNTS_PAGE = "/connect/accounts";
	public static final String PROBLEM_PAGE = "/connect/problem";

	/** Where the frontend shows what was connected, after the pick or on a reload. */
	public static final String DONE_PAGE = "/connect/done";

	private final WebTestClient client;
	private final PlatformApiStub platformApi;
	private final String link;
	private ResponseCookie session;
	private String state;

	/** Opens the link's page, which the frontend draws, then asks for the session's CSRF token as it does. */
	public OwnerBrowser(WebTestClient client, PlatformApiStub platformApi, String link) {
		this.client = client;
		this.platformApi = platformApi;
		this.link = link;
		client.get().uri(link).accept(MediaType.TEXT_HTML).exchange().expectStatus().isOk();
		keepSession(client.get().uri("/api/csrf").exchange().expectStatus().isOk().expectBody().returnResult());
	}

	public String link() {
		return link;
	}

	/** The OAuth state of the login last started. */
	public String state() {
		return state;
	}

	/** What the link offers, as its page asks for it. */
	public WebTestClient.ResponseSpec offer() {
		return client.get().uri("/api" + link).cookie(session.getName(), session.getValue()).exchange();
	}

	public URI startYouTube() {
		return start("youtube");
	}

	/** Presses "Connect" for the Platform: the answer names the Platform's consent page the frontend opens. */
	public URI start(String platformKey) {
		EntityExchangeResult<Map> started = startRequest(platformKey)
				.expectStatus().isOk()
				.expectBody(Map.class).returnResult();
		keepSession(started);
		URI consent = URI.create((String) started.getResponseBody().get("consentPage"));
		state = UriComponentsBuilder.fromUri(consent).build().getQueryParams().getFirst("state");
		return consent;
	}

	public WebTestClient.ResponseSpec startRequest(String platformKey) {
		return client.mutateWith(csrf()).post().uri("/api" + link + "/" + platformKey)
				.cookie(session.getName(), session.getValue())
				.exchange();
	}

	/** Google sends the owner back after they granted everything; the stub answers as Google would. */
	public String comeBackFromGoogle() {
		platformApi.enqueueRecorded("youtube/oauth-token-granted.json");
		platformApi.enqueueRecorded("youtube/oauth-userinfo.json");
		platformApi.enqueueRecorded("youtube/channels-mine.json");
		return accountsAfter(callback("code=code-from-google&state=" + state));
	}

	/** Meta sends the owner back after they granted every Instagram permission. */
	public String comeBackFromMetaForInstagram() {
		platformApi.enqueueRecorded("meta/oauth-access-token.json");
		platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
		platformApi.enqueueRecorded("meta/permissions-instagram-granted.json");
		platformApi.enqueueRecorded("meta/me.json");
		platformApi.enqueueRecorded("instagram/me-accounts-with-instagram.json");
		return accountsAfter(callback("instagram", "code=code-from-meta&state=" + state));
	}

	/** Meta sends the owner back after they granted every Facebook Page permission. */
	public String comeBackFromMetaForFacebook() {
		platformApi.enqueueRecorded("meta/oauth-access-token.json");
		platformApi.enqueueRecorded("meta/oauth-long-lived-token.json");
		platformApi.enqueueRecorded("meta/permissions-facebook-granted.json");
		platformApi.enqueueRecorded("meta/me.json");
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		return accountsAfter(callback("facebook", "code=code-from-meta&state=" + state));
	}

	/** The accounts the owner may pick, as the account pick page asks for them after the redirect to it. */
	private String accountsAfter(WebTestClient.ResponseSpec callback) {
		callback.expectStatus().isSeeOther().expectHeader().location(ACCOUNTS_PAGE);
		return accounts()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
	}

	public WebTestClient.ResponseSpec accounts() {
		return client.get().uri("/api" + ACCOUNTS_PAGE).cookie(session.getName(), session.getValue()).exchange();
	}

	/** What was connected, as the confirmation page asks for it. */
	public WebTestClient.ResponseSpec done() {
		return client.get().uri("/api" + DONE_PAGE).cookie(session.getName(), session.getValue()).exchange();
	}

	public WebTestClient.ResponseSpec callback(String query) {
		return callback("youtube", query);
	}

	public WebTestClient.ResponseSpec callback(String platformKey, String query) {
		return client.get().uri("/connect/callback/" + platformKey + "?" + query)
				.cookie(session.getName(), session.getValue())
				.exchange();
	}

	/** Follows the callback's redirect to the page saying what went wrong, and answers what that page asks for. */
	public WebTestClient.ResponseSpec problemAfter(WebTestClient.ResponseSpec callback) {
		callback.expectStatus().isSeeOther().expectHeader().location(PROBLEM_PAGE);
		return client.get().uri("/api" + PROBLEM_PAGE).cookie(session.getName(), session.getValue()).exchange();
	}

	/** Ticks the accounts and presses "Connect the ticked accounts": the answer says what was connected. */
	public WebTestClient.BodyContentSpec pick(String... accountIds) {
		return pickRequest(accountIds)
				.expectStatus().isOk()
				.expectBody();
	}

	public WebTestClient.ResponseSpec pickRequest(String... accountIds) {
		return pickRequestWith(Map.of("accountIds", List.of(accountIds)));
	}

	public WebTestClient.ResponseSpec pickRequestWith(Map<String, ?> body) {
		return client.mutateWith(csrf()).post().uri("/api" + ACCOUNTS_PAGE)
				.cookie(session.getName(), session.getValue())
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(body)
				.exchange();
	}

	private void keepSession(EntityExchangeResult<?> result) {
		ResponseCookie renewed = result.getResponseCookies().getFirst("SESSION");
		if (renewed != null) {
			session = renewed;
		}
	}
}
