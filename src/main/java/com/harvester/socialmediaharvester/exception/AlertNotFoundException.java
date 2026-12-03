package com.harvester.socialmediaharvester.exception;

/** No alert has the id asked for. */
public class AlertNotFoundException extends RuntimeException {

	public AlertNotFoundException(long id) {
		super("No alert with id " + id);
	}
}
