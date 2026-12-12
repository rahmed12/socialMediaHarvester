package com.harvester.socialmediaharvester.exception;

/**
 * A Platform Login that came back but could not finish, for a reason the owner may fix by starting the same Platform
 * Login again: they declined, left out permissions, or the Platform's Rate Limit or API failed.
 *
 * @param reason one of {@link PlatformLoginDeclinedException}, {@link MissingPermissionsException},
 *     {@link PlatformRateLimitReachedException} or {@link PlatformCallFailedException}
 */
public class PlatformLoginFailedException extends RuntimeException {

	private final String platformKey;

	public PlatformLoginFailedException(String platformKey, RuntimeException reason) {
		super("Platform Login on " + platformKey + " failed", reason);
		this.platformKey = platformKey;
	}

	/** The Platform whose login the owner may start again. */
	public String platformKey() {
		return platformKey;
	}

	public RuntimeException reason() {
		return (RuntimeException) getCause();
	}
}
