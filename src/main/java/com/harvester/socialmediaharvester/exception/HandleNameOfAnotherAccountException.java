package com.harvester.socialmediaharvester.exception;

/** A Handle's fixed name resolves to a different account on its Platform. */
public class HandleNameOfAnotherAccountException extends RuntimeException {

	private final String platformName;

	public HandleNameOfAnotherAccountException(String platformName) {
		super("Name of another account");
		this.platformName = platformName;
	}

	public String platformName() {
		return platformName;
	}
}
