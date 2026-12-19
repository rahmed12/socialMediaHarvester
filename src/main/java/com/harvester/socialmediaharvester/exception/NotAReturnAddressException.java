package com.harvester.socialmediaharvester.exception;

public class NotAReturnAddressException extends RuntimeException {

	public NotAReturnAddressException() {
		super("Not one of the app's Platform return addresses");
	}
}
