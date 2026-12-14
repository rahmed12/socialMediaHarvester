package com.harvester.socialmediaharvester.exception;

/**
 * A Platform Login that came back but could not finish, for a reason the owner may fix by starting it again: they
 * declined, left out permissions, or the Platform's Rate Limit or API failed.
 */
public class PlatformLoginFailedException extends RuntimeException {

	private final String platformKey;
	private final RetryablePlatformLoginFailure reason;

	public PlatformLoginFailedException(String platformKey, RetryablePlatformLoginFailure reason) {
		super("Platform Login on " + platformKey + " failed");
		this.platformKey = platformKey;
		this.reason = reason;
	}

	/** The Platform whose login the owner may start again. */
	public String platformKey() {
		return platformKey;
	}

	public RetryablePlatformLoginFailure reason() {
		return reason;
	}
}
