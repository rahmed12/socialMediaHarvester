package com.harvester.socialmediaharvester.exception;

import org.springframework.web.reactive.function.client.WebClientException;

/** Platform clients report a WebClientException as a failed call, and retry only request failures. */
public class NoRecordingException extends WebClientException {

	public static final String WHAT_TO_DO =
			"; add one under platform-responses/ and a route in RecordedRoutes, or use dev";

	public NoRecordingException(String call) {
		super("No recording for " + call + WHAT_TO_DO);
	}
}
