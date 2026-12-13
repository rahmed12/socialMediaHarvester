package com.harvester.socialmediaharvester.service;

import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.web.server.WebSession;

import com.harvester.socialmediaharvester.exception.ConnectLinkNotUsableException;
import com.harvester.socialmediaharvester.exception.ConnectOptionNotFoundException;
import com.harvester.socialmediaharvester.exception.PlatformLoginDeclinedException;
import com.harvester.socialmediaharvester.exception.PlatformLoginFailedException;
import com.harvester.socialmediaharvester.exception.PlatformLoginNotMatchedException;
import com.harvester.socialmediaharvester.exception.PlatformSwitchedOffException;
import com.harvester.socialmediaharvester.exception.RetryablePlatformLoginFailure;
import com.harvester.socialmediaharvester.model.ConnectedAccounts;
import com.harvester.socialmediaharvester.model.GrantAwaitingPick;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.service.ConnectSession.PendingGrant;
import com.harvester.socialmediaharvester.service.ConnectSession.PendingPlatformLogin;

import reactor.core.publisher.Mono;

/**
 * An account owner's Connect steps across their browser session ({@link ConnectSession}): the Platform Login under
 * way and its OAuth {@code state}, then the grant awaiting their pick, or what went wrong at the Platform.
 */
@Service
public class ConnectSessionService {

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
				.doOnNext(consentPage -> ConnectSession.of(session).startPlatformLogin(
						new PendingPlatformLogin(new Secret(linkToken), platformKey, state)));
	}

	/**
	 * The owner is back from the Platform, with a code, or with {@code error} when they declined. A failure the owner
	 * should hear about is kept for {@link #problem}; any other stays an error.
	 */
	public Mono<Outcome> finishPlatformLogin(WebSession webSession, String platformKey, String code, String state,
			String error) {
		ConnectSession session = ConnectSession.of(webSession);
		PendingPlatformLogin pending = session.platformLogin();
		if (pending == null || !pending.matches(platformKey, state)) {
			return failed(session, new PlatformLoginNotMatchedException());
		}
		session.platformLoginReturned();
		if (error != null || code == null) {
			return failed(session, new PlatformLoginFailedException(platformKey, new PlatformLoginDeclinedException()));
		}
		return connect.finishPlatformLogin(pending.linkToken().reveal(), platformKey, code)
				.map(grant -> {
					session.awaitPick(new PendingGrant(pending.linkToken(), platformKey, grant));
					return Outcome.PICK_ACCOUNTS;
				})
				.onErrorResume(ConnectSessionService::isWorthTellingTheOwner,
						failure -> failed(session, asToldTheOwner(platformKey, (RuntimeException) failure)));
	}

	/** Fails with what went wrong when the owner last came back from a Platform. */
	public Mono<Void> problem(WebSession session) {
		RuntimeException problem = ConnectSession.of(session).problem();
		return Mono.error(problem != null ? problem : new PlatformLoginNotMatchedException());
	}

	/** The finished Platform Login whose accounts the owner picks from. */
	public Mono<GrantAwaitingPick> grantAwaitingPick(WebSession session) {
		PendingGrant pending = ConnectSession.of(session).grantAwaitingPick();
		if (pending == null) {
			return Mono.error(new PlatformLoginNotMatchedException());
		}
		return Mono.just(new GrantAwaitingPick(platforms.displayName(pending.platformKey()), pending.grant()));
	}

	/** Connects the picked accounts of the grant awaiting the pick; the grant can't be picked from again. */
	public Mono<ConnectedAccounts> connect(WebSession webSession, List<String> pickedAccountIds) {
		ConnectSession session = ConnectSession.of(webSession);
		PendingGrant pending = session.grantAwaitingPick();
		if (pending == null) {
			return Mono.error(new PlatformLoginNotMatchedException());
		}
		String platformName = platforms.displayName(pending.platformKey());
		return connect.connect(pending.linkToken().reveal(), pending.platformKey(), pending.grant(), pickedAccountIds)
				.doOnNext(connected -> session.picked())
				.map(connected -> new ConnectedAccounts(platformName,
						connected.stream().map(handle -> handle.account().name()).toList()));
	}

	private static Mono<Outcome> failed(ConnectSession session, RuntimeException problem) {
		session.failed(problem);
		return Mono.just(Outcome.PROBLEM);
	}

	private static boolean isWorthTellingTheOwner(Throwable failure) {
		return failure instanceof ConnectLinkNotUsableException || failure instanceof ConnectOptionNotFoundException
				|| failure instanceof PlatformSwitchedOffException || failure instanceof RetryablePlatformLoginFailure;
	}

	/** A failure the owner may fix by starting again carries the Platform Login to start. */
	private static RuntimeException asToldTheOwner(String platformKey, RuntimeException failure) {
		return failure instanceof RetryablePlatformLoginFailure retryable
				? new PlatformLoginFailedException(platformKey, retryable)
				: failure;
	}

	private Secret newState() {
		byte[] bytes = new byte[STATE_BYTES];
		random.nextBytes(bytes);
		return new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
	}
}
