package com.harvester.socialmediaharvester.exception;

/** A Platform's API could not be reached or answered with an error. */
public non-sealed class PlatformCallFailedException extends RuntimeException
		implements RetryablePlatformLoginFailure {

	private final String platformName;

	public PlatformCallFailedException(String platformName, Throwable cause) {
		this(platformName, platformName + " API call failed", cause);
	}

	protected PlatformCallFailedException(String platformName, String message, Throwable cause) {
		super(message, cause);
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}
}
