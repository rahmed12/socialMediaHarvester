package com.harvester.socialmediaharvester.client;

import java.net.URI;

import com.harvester.socialmediaharvester.model.PlatformGrant;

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
	 * Turns the code the owner came back with into a grant. Fails with {@code MissingPermissionsException} when the
	 * owner left out a required permission, and with {@code PlatformCallFailedException} when the Platform can't be
	 * asked.
	 */
	Mono<PlatformGrant> finish(String code, URI returnAddress);
}
