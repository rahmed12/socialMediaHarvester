package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.util.List;

/**
 * A Meta Data Deletion Request: the person's Authorizations are Revoked on arrival, and the next daily purge deletes
 * all read with their tokens, Public Data included (ADR 0009); Meta and the Deletion Log see its confirmation code.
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
