package com.harvester.socialmediaharvester.exception;

/** A user account with this username, in any capitals, already exists. */
public class UsernameAlreadyInUseException extends RuntimeException {

	private final String username;

	public UsernameAlreadyInUseException(String username, Throwable cause) {
		super("Username already in use", cause);
		this.username = username;
	}

	public String username() {
		return username;
	}
}
