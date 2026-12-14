package com.harvester.socialmediaharvester.exception;

/** The Platform is switched off in its settings file. */
public final class PlatformSwitchedOffException extends RuntimeException
		implements ConnectFailureToTellTheOwner {

	private final String platformName;

	public PlatformSwitchedOffException(String platformName) {
		super("Platform switched off");
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}

	/** Told as it is: starting the Platform Login again would not fix it. */
	@Override
	public RuntimeException asToldTheOwner(String platformKey) {
		return this;
	}
}
