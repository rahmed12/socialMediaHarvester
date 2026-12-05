package com.harvester.socialmediaharvester.exception;

/** No Authorization has the id asked for. */
public class AuthorizationNotFoundException extends RuntimeException {

	public AuthorizationNotFoundException(long id) {
		super("No Authorization with id " + id);
	}
}
