package com.harvester.socialmediaharvester.exception;

/** An Authorization that is already Revoked or Replaced was disconnected: there is nothing left to end. */
public class AuthorizationEndedException extends RuntimeException {

	public AuthorizationEndedException(long id) {
		super("Authorization " + id + " has already ended");
	}
}
