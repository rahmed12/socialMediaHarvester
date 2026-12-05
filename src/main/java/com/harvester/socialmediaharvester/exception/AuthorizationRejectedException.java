package com.harvester.socialmediaharvester.exception;

/**
 * The Platform no longer accepts an Authorization's tokens: the owner's token was refused, or refreshing it failed
 * with {@code invalid_grant}. The Authorization becomes Expired; Public Data collection carries on without it.
 */
public class AuthorizationRejectedException extends RuntimeException {

	public AuthorizationRejectedException(String platformName) {
		super(platformName + " rejected the owner's token");
	}
}
