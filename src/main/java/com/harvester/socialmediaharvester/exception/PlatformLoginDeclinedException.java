package com.harvester.socialmediaharvester.exception;

/** The owner declined on the Platform's consent page, so the Platform Login brought nothing back. */
public final class PlatformLoginDeclinedException extends RuntimeException
		implements RetryablePlatformLoginFailure {

	public PlatformLoginDeclinedException() {
		super("The owner declined the Platform Login");
	}
}
