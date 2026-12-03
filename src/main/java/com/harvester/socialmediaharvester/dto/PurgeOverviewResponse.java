package com.harvester.socialmediaharvester.dto;

import java.time.Instant;
import java.util.List;

/** The last and next daily purge, and the latest due times, newest first. {@code lastPurge} is null before any. */
public record PurgeOverviewResponse(PurgeRunResponse lastPurge, Instant nextPurgeAt,
		List<PurgeRunResponse> recentRuns) {
}
