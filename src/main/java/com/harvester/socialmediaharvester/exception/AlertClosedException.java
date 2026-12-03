package com.harvester.socialmediaharvester.exception;

/** A closed alert was acknowledged: its problem has cleared, so there is nothing to acknowledge. */
public class AlertClosedException extends RuntimeException {

	public AlertClosedException(long id) {
		super("Alert " + id + " is closed");
	}
}
