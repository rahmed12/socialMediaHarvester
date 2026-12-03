package com.harvester.socialmediaharvester.exception;

/** A Platform no longer returns a Handle's account during a Collection Run. */
public class PlatformAccountNotFoundException extends RuntimeException {

	public PlatformAccountNotFoundException(String platformName) {
		super(platformName + " returned no account for the Handle");
	}
}
