package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * What the app last heard of a Platform's reported Rate Limit.
 *
 * @param usage the share last reported, or {@code null} when none was
 * @param reportedAt when {@code usage} was reported
 * @param pausedUntil until when the Platform is paused after refusing a call for its Rate Limit, or {@code null}
 */
public record ReportedRateLimitState(ReportedUsage usage, Instant reportedAt, Instant pausedUntil) {

	/** Nothing heard yet: every call may go. */
	public static final ReportedRateLimitState NOTHING_REPORTED = new ReportedRateLimitState(null, null, null);

	/**
	 * Whether a run of this kind may make a call now: not while the Platform is paused, nor while the last
	 * reported share, still recent, is at or past the kind's threshold.
	 */
	public boolean allowsACall(ReportedRateLimit rateLimit, CollectionRunKind kind, Instant now) {
		if (pausedUntil != null && now.isBefore(pausedUntil)) {
			return false;
		}
		boolean recent = usage != null && now.isBefore(reportedAt.plus(rateLimit.recheckAfter()));
		return !recent || usage.highest() < rateLimit.pausePercentFor(kind);
	}
}
