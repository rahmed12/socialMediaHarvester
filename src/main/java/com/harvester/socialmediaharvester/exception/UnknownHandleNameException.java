package com.harvester.socialmediaharvester.exception;

/** The Platform knows no Handle with this name. */
public class UnknownHandleNameException extends RuntimeException {

	private final String platformName;

	public UnknownHandleNameException(String platformName) {
		super("Unknown Handle name");
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}
}
