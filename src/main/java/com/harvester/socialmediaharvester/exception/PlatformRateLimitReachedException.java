package com.harvester.socialmediaharvester.exception;

/**
 * A Platform's Rate Limit has no room for a call, by the Platform's refusal or the core's counter. Not a run failure:
 * the Harvester stops with a partial Harvest; a lookup or Platform Login is unavailable until it resets.
 */
public final class PlatformRateLimitReachedException extends RuntimeException
		implements RetryablePlatformLoginFailure {

	private final String platformName;

	public PlatformRateLimitReachedException(String platformName) {
		super(platformName + " refused a call: its Rate Limit was reached");
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}
}
