package com.harvester.socialmediaharvester.exception;

/** No Handle, or only a removed one, has this id. */
public class HandleNotFoundException extends RuntimeException {

	public HandleNotFoundException() {
		super("Handle not found");
	}
}
