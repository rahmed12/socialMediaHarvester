package com.harvester.socialmediaharvester.exception;

/** A Collection Run was asked for on a Stopped Handle, which takes none until it is restarted. */
public class HandleStoppedException extends RuntimeException {

	public HandleStoppedException() {
		super("The Handle is stopped");
	}
}
