package com.harvester.socialmediaharvester.exception;

/** Another Brand, not removed, has this name in any case. */
public class BrandNameInUseException extends RuntimeException {

	public BrandNameInUseException(Throwable cause) {
		super("Brand name in use", cause);
	}
}
