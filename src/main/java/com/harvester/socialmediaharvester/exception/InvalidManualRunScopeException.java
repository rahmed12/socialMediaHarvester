package com.harvester.socialmediaharvester.exception;

/** A Manual Run request that names no scope, or more than one. */
public class InvalidManualRunScopeException extends RuntimeException {

	public InvalidManualRunScopeException() {
		super("Manual Run request names no scope or more than one");
	}
}
