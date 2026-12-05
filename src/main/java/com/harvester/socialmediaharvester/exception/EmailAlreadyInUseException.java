package com.harvester.socialmediaharvester.exception;

/** A user account with this email, in any case, already exists. */
public class EmailAlreadyInUseException extends RuntimeException {

	public EmailAlreadyInUseException(Throwable cause) {
		super("Email already in use", cause);
	}
}
