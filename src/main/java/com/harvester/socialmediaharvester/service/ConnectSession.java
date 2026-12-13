package com.harvester.socialmediaharvester.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

import org.springframework.web.server.WebSession;

import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.Secret;

/**
 * What an account owner's browser session holds between Connect steps: at most one Platform Login under way, then
 * the grant awaiting their pick, or what went wrong when they came back from the Platform.
 */
final class ConnectSession {

	private static final String PENDING_PLATFORM_LOGIN = ConnectSession.class.getName() + ".pendingPlatformLogin";
	private static final String PENDING_GRANT = ConnectSession.class.getName() + ".pendingGrant";
	private static final String PROBLEM = ConnectSession.class.getName() + ".problem";

	private final Map<String, Object> attributes;

	private ConnectSession(Map<String, Object> attributes) {
		this.attributes = attributes;
	}

	static ConnectSession of(WebSession session) {
		return new ConnectSession(session.getAttributes());
	}

	/** A new Platform Login replaces whatever an earlier one left behind. */
	void startPlatformLogin(PendingPlatformLogin login) {
		attributes.remove(PENDING_GRANT);
		attributes.remove(PROBLEM);
		attributes.put(PENDING_PLATFORM_LOGIN, login);
	}

	/** The Platform Login under way, or {@code null}. */
	PendingPlatformLogin platformLogin() {
		return (PendingPlatformLogin) attributes.get(PENDING_PLATFORM_LOGIN);
	}

	/** The owner came back from the Platform Login under way, so it can't be finished twice. */
	void platformLoginReturned() {
		attributes.remove(PENDING_PLATFORM_LOGIN);
	}

	void awaitPick(PendingGrant grant) {
		attributes.put(PENDING_GRANT, grant);
	}

	/** The grant awaiting the owner's pick, or {@code null}. */
	PendingGrant grantAwaitingPick() {
		return (PendingGrant) attributes.get(PENDING_GRANT);
	}

	void picked() {
		attributes.remove(PENDING_GRANT);
	}

	void failed(RuntimeException problem) {
		attributes.remove(PENDING_GRANT);
		attributes.put(PROBLEM, problem);
	}

	/** What went wrong when the owner last came back from a Platform, or {@code null}. */
	RuntimeException problem() {
		return (RuntimeException) attributes.get(PROBLEM);
	}

	/**
	 * A Platform Login under way: the link it started from and the OAuth {@code state} it must come back with. Both
	 * are bearer values, held as {@link Secret} so the session never prints them.
	 */
	record PendingPlatformLogin(Secret linkToken, String platformKey, Secret state) {

		/** Compares the state in constant time, so its value can't be guessed from how long a refusal takes. */
		boolean matches(String returnedPlatformKey, String returnedState) {
			return platformKey.equals(returnedPlatformKey) && returnedState != null && MessageDigest.isEqual(
					state.reveal().getBytes(StandardCharsets.UTF_8), returnedState.getBytes(StandardCharsets.UTF_8));
		}
	}

	/** A finished Platform Login waiting for the owner to pick accounts. */
	record PendingGrant(Secret linkToken, String platformKey, PlatformGrant grant) {

		/** Leaves out the grant: it names the person who granted it and the accounts they manage. */
		@Override
		public String toString() {
			return "PendingGrant[linkToken=" + linkToken + ", platformKey=" + platformKey + "]";
		}
	}
}
