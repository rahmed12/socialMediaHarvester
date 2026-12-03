package com.harvester.socialmediaharvester.exception;

/** No Brand, or only a removed one, has this id. */
public class BrandNotFoundException extends RuntimeException {

	public BrandNotFoundException() {
		super("Brand not found");
	}
}
