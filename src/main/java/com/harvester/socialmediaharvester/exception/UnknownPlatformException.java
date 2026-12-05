package com.harvester.socialmediaharvester.exception;

/** No Platform plug-in has this key. */
public class UnknownPlatformException extends RuntimeException {

	public UnknownPlatformException() {
		super("Unknown Platform");
	}
}
