package com.harvester.socialmediaharvester.exception;

/** The Platform is switched off in its settings file. */
public class PlatformSwitchedOffException extends RuntimeException {

	private final String platformName;

	public PlatformSwitchedOffException(String platformName) {
		super("Platform switched off");
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}
}
