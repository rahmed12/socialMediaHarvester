package com.harvester.socialmediaharvester.exception;

/** A Manual Run request that names no scope, or more than one. */
public class InvalidManualRunScopeException extends RuntimeException {

	public InvalidManualRunScopeException() {
		super("A Manual Run covers one Handle, one Brand (on one Platform or all of them) or one whole Platform");
	}
}
