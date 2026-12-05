package com.harvester.socialmediaharvester.exception;

/**
 * A Platform callback (Meta's deauthorize or Data Deletion Request) whose signed request is missing, malformed or not
 * signed for our app by any Platform's login. The request is never part of the message.
 */
public class InvalidSignedRequestException extends RuntimeException {

	public InvalidSignedRequestException() {
		super("Callback without a valid signed request");
	}
}
