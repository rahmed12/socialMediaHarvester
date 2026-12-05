package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.DeletionReason;
import com.harvester.socialmediaharvester.model.DeletionScope;

/** One Deletion Log entry: row counts only, never the deleted content. */
public record DeletionLogEntryResponse(long id, String platform, String platformName, DeletionScope scope,
		DeletionReason reason, Instant requestedAt, Instant completedAt, long rawPayloads, long posts,
		long metricSnapshots, long handleSnapshots, String confirmationCode) {
}
