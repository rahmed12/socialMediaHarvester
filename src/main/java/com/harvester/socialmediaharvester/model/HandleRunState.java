package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * How a Handle's Collection Runs have gone since its last Completed run, for the alert rules.
 *
 * @param lastCompletedAt when its last Completed run ended, or {@code null} if none has
 * @param failedRunId its latest Failed run since then, or {@code null}
 * @param partialRunId its first Partial run since then, or {@code null}
 */
public record HandleRunState(long handleId, String name, HandleStatus status, Instant createdAt,
		Instant lastCompletedAt, Long failedRunId, Instant failedAt, Long partialRunId, Instant partialEndedAt) {
}
