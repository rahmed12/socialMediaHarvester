package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.PurgeRunStatus;

/** One due time of the daily purge and what became of it. */
public record PurgeRunResponse(Instant scheduledFor, PurgeRunStatus status, Instant startedAt, Instant endedAt,
		String failure) {
}
