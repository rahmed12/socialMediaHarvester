package com.harvester.socialmediaharvester.exception;

/**
 * A Platform refused a call because its Rate Limit was reached. Not a failure: the Harvester stops early with a
 * partial Harvest.
 */
public class PlatformRateLimitReachedException extends RuntimeException {

	public PlatformRateLimitReachedException(String platformName) {
		super(platformName + " refused a call: its Rate Limit was reached");
	}
}
