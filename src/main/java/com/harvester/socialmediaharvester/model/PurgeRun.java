package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * One due time of the daily purge (ADR 0009) and what became of it. The alerts module reads these to raise "purge
 * failed" and "purge missed".
 *
 * @param scheduledFor when the purge was due, at the configured UTC hour
 * @param startedAt {@code null} for a Missed purge
 * @param endedAt {@code null} while it runs and for a Missed purge
 * @param failure the kind of error that ended a Failed purge, never deleted content
 */
public record PurgeRun(Long id, Instant scheduledFor, PurgeRunStatus status, Instant startedAt, Instant endedAt,
		String failure) {
}
