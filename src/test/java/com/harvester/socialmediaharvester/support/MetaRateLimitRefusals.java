package com.harvester.socialmediaharvester.support;

import java.util.Map;

/**
 * Meta's refusal of a call because a Rate Limit is used up, with any of its Rate Limit codes: the recorded code 4
 * answer with its code changed, since the others are too rare to record.
 */
public final class MetaRateLimitRefusals {

	/** The app's Rate Limit, for every Handle at once: the one code that pauses Collection Runs. */
	public static final int APPLICATION_REQUEST_LIMIT = 4;

	/** One user's Rate Limit. */
	public static final int USER_REQUEST_LIMIT = 17;

	/** The business use case Rate Limit of Instagram calls. */
	public static final int INSTAGRAM_BUSINESS_USE_CASE_LIMIT = 80002;

	private static final String RECORDING = "facebook/error-application-request-limit.json";
	private static final int FORBIDDEN = 403;

	private MetaRateLimitRefusals() {
	}

	/** Queues Meta's refusal with this Rate Limit code as the stub's next answer. */
	public static void enqueue(PlatformApiStub meta, int code) {
		meta.enqueueRecorded(RECORDING, FORBIDDEN, Map.of(),
				recording -> recording.replace("\"code\": " + APPLICATION_REQUEST_LIMIT, "\"code\": " + code));
	}
}
