package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * One entry of the Deletion Log: what was deleted, why and when, and how many rows, never the deleted content.
 *
 * @param purgeRunId the daily purge that did it
 * @param requestedAt when the deletion was asked for: the start of the purge
 * @param confirmationCode the code a Meta Data Deletion Request was answered with; {@code null} otherwise
 */
public record DeletionLogEntry(Long id, Long purgeRunId, String platformKey, DeletionScope scope,
		DeletionReason reason, Instant requestedAt, Instant completedAt, DeletedRows deleted, String confirmationCode) {
}
