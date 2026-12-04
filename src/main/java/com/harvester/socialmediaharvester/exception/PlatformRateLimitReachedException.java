package com.harvester.socialmediaharvester.exception;

/**
 * A Platform's Rate Limit has no room for a call: the Platform refused it, or the core's counter did before it was
 * made. Not a failure in a run: the Harvester stops early with a partial Harvest. A Handle lookup or a Platform Login
 * refused this way is answered as unavailable until the limit resets.
 */
public class PlatformRateLimitReachedException extends RuntimeException {

	private final String platformName;

	public PlatformRateLimitReachedException(String platformName) {
		super(platformName + " refused a call: its Rate Limit was reached");
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}
}
