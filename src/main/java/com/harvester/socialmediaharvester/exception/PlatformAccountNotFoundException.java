package com.harvester.socialmediaharvester.exception;

/**
 * A Platform reports a lasting problem with a Handle's account during a Collection Run (the account is gone or its
 * name is unknown): the Handle becomes a Stopped Handle.
 */
public class PlatformAccountNotFoundException extends RuntimeException {

	public PlatformAccountNotFoundException(String platformName) {
		super(platformName + " returned no account for the Handle");
	}
}
