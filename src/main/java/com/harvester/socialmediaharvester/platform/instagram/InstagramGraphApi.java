package com.harvester.socialmediaharvester.platform.instagram;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

	private static final Logger log = LoggerFactory.getLogger(InstagramGraphApi.class);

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
	Mono<Answer> discover(String fields, SystemUserTokens tokens) {
		return Mono.defer(() -> {
			if (!settings.hasSystemCredential()) {
				return Mono.error(new SystemCredentialFailedException(DISPLAY_NAME,
						"set " + InstagramSettings.DISCOVERY_ACCOUNT_VARIABLE + " and "
								+ InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES));
			}
			return graph.get(settings.discoveryAccountId(), Map.of("fields", fields), tokens.current());
		});
	}

	/** A fresh ladder of System User tokens, for one Harvest or one lookup. */
	SystemUserTokens systemUserTokens() {
		return new SystemUserTokens(settings.systemUserTokens());
	}

	/**
	 * The System User tokens Business Discovery tries, in order: Instagram's own, then Facebook's. Once Meta rejects
	 * one, the rest of the Harvest or lookup uses the next.
	 */
	static final class SystemUserTokens {

		private final Deque<Secret> left;

		SystemUserTokens(List<Secret> tokens) {
			this.left = new ArrayDeque<>(tokens);
		}

		/** The token in use; {@code null} with none set. */
		Secret current() {
			return left.peekFirst();
		}

		/**
		 * Whether Meta rejecting the token in use (invalid, expired or lacking a permission) moved on to the next
		 * one, so the call is worth making again.
		 */
		boolean fallBackFrom(Answer answer) {
			if (!answer.refused() || !answer.error().isCredentialRefused() || left.size() < 2) {
				return false;
			}
			left.removeFirst();
			log.warn("Meta rejected Instagram's System User token with error code {}; falling back to Facebook's",
					answer.error().code());
			return true;
		}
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
