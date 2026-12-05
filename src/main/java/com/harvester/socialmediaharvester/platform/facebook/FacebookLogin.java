package com.harvester.socialmediaharvester.platform.facebook;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.harvester.socialmediaharvester.client.MetaLogin;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.OwnerTokens;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * Connect Facebook: the shared Meta login asking for the Page permissions, then the Pages the owner manages. Each
 * picked Page's Authorization holds its Page token, which Meta issues without an expiry for a long-lived user token;
 * the user token itself isn't kept.
 */
class FacebookLogin implements PlatformLogin {

	/** Each permission an Authorization needs, worded for the owner. */
	private static final Map<String, String> REQUIRED_PERMISSIONS = requiredPermissions();
	private static final String PAGE_FIELDS = "id,name,username,access_token";

	private final MetaLogin meta;

	FacebookLogin(MetaLogin meta) {
		this.meta = meta;
	}

	private static Map<String, String> requiredPermissions() {
		Map<String, String> permissions = new LinkedHashMap<>();
		permissions.put("pages_show_list", "Show a list of the Pages you manage");
		permissions.put("pages_read_engagement", "Read content posted on your Page");
		permissions.put("read_insights", "Read Insights of your Page and its posts");
		return permissions;
	}

	@Override
	public URI consentPage(URI returnAddress, String state) {
		return meta.consentPage(returnAddress, state, REQUIRED_PERMISSIONS.keySet());
	}

	@Override
	public Mono<PlatformGrant> finish(String code, URI returnAddress, RateLimitCounter rateLimit) {
		return meta.finish(code, returnAddress, REQUIRED_PERMISSIONS, rateLimit)
				.flatMap(owner -> meta.pages(owner.userToken(), PAGE_FIELDS, rateLimit)
						.map(pages -> new PlatformGrant(owner.user(), null, facebookPages(pages))));
	}

	/** A Page token has no refresh token, so the core never asks for a refresh; Meta would refuse one. */
	@Override
	public Mono<OwnerTokens> refresh(Secret refreshToken) {
		return Mono.error(new AuthorizationRejectedException(FacebookGraphApi.DISPLAY_NAME));
	}

	/**
	 * Asks Meta nothing: Meta's grant is the person's, covering every account they connected on Facebook and Instagram,
	 * and withdrawing it would end those Authorizations too.
	 */
	@Override
	public Mono<Void> revoke(Secret token) {
		return Mono.empty();
	}

	/** An Admin's Disconnect keeps the Page token sealed, so the Authorization can be turned back on (ADR 0005). */
	@Override
	public boolean keepsTokenOnDisconnect() {
		return true;
	}

	@Override
	public Mono<Boolean> stillAccepts(Secret token, RateLimitCounter rateLimit) {
		return meta.stillAccepts(token, rateLimit);
	}

	@Override
	public Optional<String> signedCallbackUser(String signedRequest) {
		return meta.signedCallbackUser(signedRequest);
	}

	/** One account per Page that came with its Page token, named {@code @username}, else by the Page's name. */
	private static List<GrantableAccount> facebookPages(List<JsonNode> pages) {
		return pages.stream()
				.map(FacebookLogin::facebookPage)
				.flatMap(Optional::stream)
				.toList();
	}

	private static Optional<GrantableAccount> facebookPage(JsonNode page) {
		String pageId = page.path("id").asString(null);
		String pageToken = page.path("access_token").asString(null);
		if (pageId == null || pageToken == null) {
			return Optional.empty();
		}
		String username = page.path("username").asString(null);
		String name = username != null ? "@" + username : page.path("name").asString(pageId);
		return Optional.of(new GrantableAccount(pageId, name, new OwnerTokens(new Secret(pageToken), null, null)));
	}
}
