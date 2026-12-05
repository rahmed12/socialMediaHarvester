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
	 * Turns the code the owner came back with into a grant, charging each call to the Platform's API to
	 * {@code rateLimit} first, as a Harvester does. Fails with {@code MissingPermissionsException} when the owner left
	 * out a required permission, with {@code PlatformRateLimitReachedException}, making no further call, when the
	 * counter refuses one, and with {@code PlatformCallFailedException} when the Platform can't be asked.
	 */
	Mono<PlatformGrant> finish(String code, URI returnAddress, RateLimitCounter rateLimit);

	/**
	 * A fresh access token for an Authorization, from its refresh token; the refresh token in the answer is null
	 * when the Platform keeps the old one. Fails with {@code AuthorizationRejectedException} when the Platform
	 * refuses the refresh token ({@code invalid_grant}), and with {@code PlatformCallFailedException} when it can't
	 * be asked.
	 */
	Mono<OwnerTokens> refresh(Secret refreshToken);

	/**
	 * Withdraws the grant behind this token at the Platform (ADR 0005: a Revoked Authorization's tokens are revoked
	 * at the Platform), so the token stops working there too. A token the Platform no longer accepts counts as
	 * revoked. Fails with {@code PlatformCallFailedException} when the Platform can't be asked.
	 */
	Mono<Void> revoke(Secret token);

	/**
	 * The Platform user a callback from the Platform is about (Meta's deauthorize and Data Deletion Request
	 * callbacks), when the Platform signed it for our app; empty when the signature doesn't check out, or when the
	 * Platform sends no such callbacks. The id is the one this login records as who granted an Authorization.
	 */
	default Optional<String> signedCallbackUser(String signedRequest) {
		return Optional.empty();
	}
}
