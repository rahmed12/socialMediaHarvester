package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.util.List;

/**
 * A Meta Data Deletion Request: Meta asked, on a person's behalf, that we delete their data. Every Authorization the
 * person had granted is Revoked when it arrives, and the next daily purge deletes everything read with their tokens,
 * Public Data included (ADR 0009). Its confirmation code is what Meta was answered with and what its status page and
 * the Deletion Log show.
 *
 * @param platformKeys the Platforms the request covers: those whose Platform Login checked Meta's signature
 * @param purgeRunId the daily purge that carried it out; {@code null} while it waits
 * @param completedAt when that purge finished deleting; {@code null} while it waits
 */
public record DataDeletionRequest(Long id, String confirmationCode, List<String> platformKeys, Instant requestedAt,
		Long purgeRunId, Instant completedAt) {

	public boolean isCompleted() {
		return completedAt != null;
	}
}
