package com.harvester.socialmediaharvester.exception;

import org.springframework.web.reactive.function.client.WebClientException;

/** Platform clients report a WebClientException as a failed call, and retry only request failures. */
public class NoRecordingException extends WebClientException {

	public NoRecordingException(String call) {
		super("No recording for " + call);
	}
}
