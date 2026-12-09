package com.harvester.socialmediaharvester.client;

import java.net.URI;
import java.util.Optional;

import com.harvester.socialmediaharvester.model.OwnerTokens;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;

/**
 * A Platform's own Platform Login (ADR 0004): the OAuth start and finish through which an account owner grants
 * Authorizations. It lives in its Platform's plug-in package and is reached through {@link Platform#login()}.
 */
public interface PlatformLogin {

	/**
	 * The Platform's consent page to send the owner to, asking for every permission the Platform's Authorizations
	 * need. The Platform sends the owner back to {@code returnAddress} with a code and {@code state} unchanged.
	 */
	URI consentPage(URI returnAddress, String state);

	/**
	 * Turns the code the owner came back with into a grant, charging calls to {@code rateLimit} as a Harvester does.
	 * Fails with {@code MissingPermissionsException} when the owner left out a required permission.
	 */
	Mono<PlatformGrant> finish(String code, URI returnAddress, RateLimitCounter rateLimit);

	/**
	 * A fresh access token from a refresh token; the answer's refresh token is null if the Platform keeps the old one.
	 * Fails with {@code AuthorizationRejectedException} when the Platform refuses it ({@code invalid_grant}).
	 */
	Mono<OwnerTokens> refresh(Secret refreshToken);

	/**
	 * Withdraws the grant behind this token at the Platform (ADR 0005), so it stops working there too. A token the
	 * Platform no longer accepts counts as revoked.
	 */
	Mono<Void> revoke(Secret token);

	/**
	 * Whether an Admin's Disconnect keeps the token sealed instead of wiping and revoking it, so an Admin can turn the
	 * Authorization back on (ADR 0005's exception for Meta).
	 */
	default boolean keepsTokenOnDisconnect() {
		return false;
	}

	/**
	 * Whether the Platform still accepts a token a Disconnect kept, checked with one cheap call charged to
	 * {@code rateLimit}.
	 */
	default Mono<Boolean> stillAccepts(Secret token, RateLimitCounter rateLimit) {
		return Mono.just(false);
	}

	/**
	 * The Platform user a signed callback (Meta's deauthorize and Data Deletion Request) is about, the id this login
	 * records as who granted; empty when the signature doesn't check out or the Platform sends no such callbacks.
	 */
	default Optional<String> signedCallbackUser(String signedRequest) {
		return Optional.empty();
	}
}
