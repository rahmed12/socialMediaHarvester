package com.harvester.socialmediaharvester.platform.instagram;

import java.util.Map;

import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Answer;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Error;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;

/**
 * Calls to the Meta Graph API through our own Instagram professional account, with the System User token (a System
 * Credential), made by the shared {@link MetaGraphApi}: the token in the {@code Authorization} header, the
 * {@code appsecret_proof} when the app secret is set, and Meta's reported usage with every answer.
 */
class InstagramGraphApi {

	static final String DISPLAY_NAME = "Instagram";

	private static final int UNKNOWN_USER = 110;
	private static final int UNKNOWN_USERNAME_SUBCODE = 2207013;

	private final InstagramSettings settings;
	private final MetaGraphApi graph;

	InstagramGraphApi(InstagramSettings settings, WebClient.Builder webClients) {
		this.settings = settings;
		this.graph = new MetaGraphApi(DISPLAY_NAME, settings.baseUrl(), settings.apiVersion(), settings.appSecret(),
				settings.calls(), webClients);
	}

	/** The shared Graph API calls, for the Platform Login. */
	MetaGraphApi graph() {
		return graph;
	}

	/** The Graph API version every call names, such as {@code v27.0}. */
	String version() {
		return graph.version();
	}

	/**
	 * {@code GET /<our account>?fields=<fields>}. An error Meta answers with is an {@link Answer} too, so its
	 * reported usage is kept; fails with {@link SystemCredentialFailedException} when the System Credential isn't
	 * set, and with {@link PlatformCallFailedException} when Meta can't be reached or keeps failing.
	 */
	Mono<Answer> discover(String fields) {
		return Mono.defer(() -> {
			if (!settings.hasSystemCredential()) {
				return Mono.error(new SystemCredentialFailedException(DISPLAY_NAME,
						"set " + InstagramSettings.DISCOVERY_ACCOUNT_VARIABLE + " and "
								+ MetaGraphApi.SYSTEM_USER_TOKEN_VARIABLE));
			}
			return graph.get(settings.discoveryAccountId(), Map.of("fields", fields), settings.systemUserToken());
		});
	}

	/**
	 * {@code GET /<path>?<query>} with the owner's Page token, for an Authorized Handle. Fails with
	 * {@link PlatformCallFailedException} when Meta can't be reached or keeps failing.
	 */
	Mono<Answer> withOwnerToken(String path, Map<String, String> query, Secret ownerToken) {
		return graph.get(path, query, ownerToken);
	}

	/** Code 110 with subcode 2207013: no professional account has this username. */
	static boolean isUnknownUsername(Error error) {
		return error.code() == UNKNOWN_USER && error.subcode() == UNKNOWN_USERNAME_SUBCODE;
	}
}
