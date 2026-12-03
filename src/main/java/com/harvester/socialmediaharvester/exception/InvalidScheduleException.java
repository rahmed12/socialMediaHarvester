package com.harvester.socialmediaharvester.exception;

/** A Collection Schedule that can't be saved; the message says why in the app's own words. */
public class InvalidScheduleException extends RuntimeException {

	public InvalidScheduleException(String reason) {
		super(reason);
	}
}
