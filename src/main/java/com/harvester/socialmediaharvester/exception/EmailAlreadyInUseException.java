package com.harvester.socialmediaharvester.exception;

/**
 * A user account with this email, in any case, already exists. Not mapped to an HTTP
 * status yet: that comes with the first endpoint that creates accounts.
 */
public class EmailAlreadyInUseException extends RuntimeException {

	public EmailAlreadyInUseException(Throwable cause) {
		super("Email already in use", cause);
	}
}
