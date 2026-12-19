package com.harvester.socialmediaharvester.exception;

import org.springframework.web.reactive.function.client.WebClientException;

/**
 * The {@code local} profile has no recorded response for a Platform call. A {@link WebClientException}, so the
 * Platform clients report it as a failed call, and since it is not a request failure it is not retried.
 */
public class NoRecordingException extends WebClientException {

	/** @param call the method and the address, credentials masked */
	public NoRecordingException(String call) {
		super("No recording for " + call);
	}
}
