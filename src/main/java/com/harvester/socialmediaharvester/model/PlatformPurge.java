package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * A whole-Platform purge: an Admin's request to delete everything collected from one Platform, carried out by the
 * next daily purge (ADR 0009).
 *
 * @param purgeRunId the daily purge that carried it out; {@code null} while it waits
 * @param completedAt when that purge finished deleting; {@code null} while it waits
 */
public record PlatformPurge(Long id, String platformKey, Instant requestedAt, Long purgeRunId, Instant completedAt) {
}
