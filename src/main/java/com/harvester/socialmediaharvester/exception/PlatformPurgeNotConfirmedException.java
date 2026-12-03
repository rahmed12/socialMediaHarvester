package com.harvester.socialmediaharvester.exception;

/** A whole-Platform purge asked for without typing the Platform's name to confirm it. */
public class PlatformPurgeNotConfirmedException extends RuntimeException {

	private final String platformName;

	public PlatformPurgeNotConfirmedException(String platformName) {
		super("Whole-Platform purge not confirmed");
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}
}
