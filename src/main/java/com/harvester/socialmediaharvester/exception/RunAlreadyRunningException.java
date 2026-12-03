package com.harvester.socialmediaharvester.exception;

/** The Handle already has a Collection Run running; a Handle runs one at a time. */
public class RunAlreadyRunningException extends RuntimeException {

	public RunAlreadyRunningException() {
		super("A Collection Run is already running on this Handle");
	}
}
