package com.harvester.socialmediaharvester.exception;

/** No user account has this id. */
public class UserAccountNotFoundException extends RuntimeException {

	public UserAccountNotFoundException(long id) {
		super("No user account with id " + id);
	}
}
