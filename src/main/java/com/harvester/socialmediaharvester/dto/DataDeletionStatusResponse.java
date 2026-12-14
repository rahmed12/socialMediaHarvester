package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

/**
 * Where a Meta Data Deletion Request stands, for its public status page.
 *
 * @param completedAt when the daily purge deleted the data; {@code null} while it waits
 */
public record DataDeletionStatusResponse(String confirmationCode, Instant requestedAt, Instant completedAt) {
}
