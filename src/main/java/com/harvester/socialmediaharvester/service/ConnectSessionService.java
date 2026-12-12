package com.harvester.socialmediaharvester.service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.web.server.WebSession;

import com.harvester.socialmediaharvester.exception.ConnectLinkNotUsableException;
import com.harvester.socialmediaharvester.exception.MissingPermissionsException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformLoginDeclinedException;
import com.harvester.socialmediaharvester.exception.PlatformLoginFailedException;
import com.harvester.socialmediaharvester.exception.PlatformLoginNotMatchedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.exception.PlatformSwitchedOffException;
import com.harvester.socialmediaharvester.exception.UnknownPlatformException;
import com.harvester.socialmediaharvester.model.ConnectedAccounts;
import com.harvester.socialmediaharvester.model.GrantAwaitingPick;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;

/**
 * An account owner's Connect steps across their browser session: the OAuth {@code state} of the Platform Login under
 * way, then the grant awaiting their pick and what it connected, or what went wrong at the Platform. Starting a
 * Platform Login forgets the previous one's outcome.
 */
@Service
public class ConnectSessionService {

	private static final String PENDING_PLATFORM_LOGIN =
			ConnectSessionService.class.getName() + ".pendingPlatformLogin";
	private static final String PENDING_GRANT = ConnectSessionService.class.getName() + ".pendingGrant";
	private static final String CONNECTED = ConnectSessionService.class.getName() + ".connected";
	private static final String PROBLEM = ConnectSessionService.class.getName() + ".problem";
	private static final int STATE_BYTES = 32;

	private final ConnectService connect;
	private final PlatformRegistry platforms;
	private final SecureRandom random = new SecureRandom();

	public ConnectSessionService(ConnectService connect, PlatformRegistry platforms) {
		this.connect = connect;
		this.platforms = platforms;
	}

	/** Where the owner comes back from the Platform's consent page. */
	public enum Outcome {
		/** The Platform Login finished: the owner picks the accounts to connect. */
		PICK_ACCOUNTS,
		/** It did not: {@link #problem} says why. */
		PROBLEM
	}

	/** The Platform's consent page, for a new Platform Login with its own OAuth {@code state}. */
	public Mono<URI> startPlatformLogin(WebSession session, String linkToken, String platformKey) {
		Secret state = newState();
		return connect.startPlatformLogin(linkToken, platformKey, state.reveal())
				.doOnNext(consentPage -> {
					session.getAttributes().remove(PENDING_GRANT);
					session.getAttributes().remove(CONNECTED);
					session.getAttributes().remove(PROBLEM);
					session.getAttributes().put(PENDING_PLATFORM_LOGIN,
							new PendingPlatformLogin(new Secret(linkToken), platformKey, state));
				});
	}

	/**
	 * The owner is back from the Platform, with a code, or with {@code error} when they declined. A failure the owner
	 * should hear about is kept for {@link #problem}; any other stays an error.
	 */
	public Mono<Outcome> finishPlatformLogin(WebSession session, String platformKey, String code, String state,
			String error) {
		PendingPlatformLogin pending = session.getAttribute(PENDING_PLATFORM_LOGIN);
		if (pending == null || !pending.matches(platformKey, state)) {
			return keepProblem(session, new PlatformLoginNotMatchedException());
		}
		session.getAttributes().remove(PENDING_PLATFORM_LOGIN);
		if (error != null || code == null) {
			return keepProblem(session, new PlatformLoginFailedException(platformKey,
					new PlatformLoginDeclinedException()));
		}
		return connect.finishPlatformLogin(pending.linkToken().reveal(), platformKey, code)
				.map(grant -> {
					session.getAttributes().put(PENDING_GRANT,
							new PendingGrant(pending.linkToken(), platformKey, grant));
					return Outcome.PICK_ACCOUNTS;
				})
				.onErrorResume(ConnectSessionService::isWorthTellingTheOwner,
						failure -> keepProblem(session, retryable(platformKey, (RuntimeException) failure)));
	}

	/** Fails with what went wrong when the owner last came back from a Platform. */
	public Mono<Void> problem(WebSession session) {
		RuntimeException problem = session.getAttribute(PROBLEM);
		return Mono.error(problem != null ? problem : new PlatformLoginNotMatchedException());
	}

	/** The finished Platform Login whose accounts the owner picks from. */
	public Mono<GrantAwaitingPick> grantAwaitingPick(WebSession session) {
		PendingGrant pending = session.getAttribute(PENDING_GRANT);
		if (pending == null) {
			return Mono.error(new PlatformLoginNotMatchedException());
		}
		return Mono.just(new GrantAwaitingPick(platforms.displayName(pending.platformKey()), pending.grant()));
	}

	/**
	 * Connects the picked accounts of the grant awaiting the pick, and keeps what was connected for
	 * {@link #connected}.
	 */
	public Mono<ConnectedAccounts> connect(WebSession session, List<String> pickedAccountIds) {
		PendingGrant pending = session.getAttribute(PENDING_GRANT);
		if (pending == null) {
			return Mono.error(new PlatformLoginNotMatchedException());
		}
		String platformName = platforms.displayName(pending.platformKey());
		return connect.connect(pending.linkToken().reveal(), pending.platformKey(), pending.grant(), pickedAccountIds)
				.map(connected -> new ConnectedAccounts(platformName,
						connected.stream().map(handle -> handle.account().name()).toList()))
				.doOnNext(connected -> {
					session.getAttributes().remove(PENDING_GRANT);
					session.getAttributes().put(CONNECTED, connected);
				});
	}

	/** What the owner's last pick in this browser connected. */
	public Mono<ConnectedAccounts> connected(WebSession session) {
		ConnectedAccounts connected = session.getAttribute(CONNECTED);
		return connected != null ? Mono.just(connected) : Mono.error(new PlatformLoginNotMatchedException());
	}

	private static Mono<Outcome> keepProblem(WebSession session, RuntimeException problem) {
		session.getAttributes().remove(PENDING_GRANT);
		session.getAttributes().put(PROBLEM, problem);
		return Mono.just(Outcome.PROBLEM);
	}

	private static boolean isWorthTellingTheOwner(Throwable failure) {
		return failure instanceof ConnectLinkNotUsableException || failure instanceof UnknownPlatformException
				|| failure instanceof PlatformSwitchedOffException || isRetryable(failure);
	}

	private static boolean isRetryable(Throwable failure) {
		return failure instanceof MissingPermissionsException || failure instanceof PlatformRateLimitReachedException
				|| failure instanceof PlatformCallFailedException;
	}

	private static RuntimeException retryable(String platformKey, RuntimeException failure) {
		return isRetryable(failure) ? new PlatformLoginFailedException(platformKey, failure) : failure;
	}

	private Secret newState() {
		byte[] bytes = new byte[STATE_BYTES];
		random.nextBytes(bytes);
		return new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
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
