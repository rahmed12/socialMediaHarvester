package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;

/**
 * A Collection Run and what it collected; counts are {@code null} when not given, {@code startedAt} while queued.
 * {@code overrideDays} is a Manual Run's Tracking Window Override, {@code null} when it reads its Handle's window.
 */
public record CollectionRunResponse(long id, long handleId, CollectionRunKind kind, CollectionRunStatus status,
		int trackingWindowDays, Integer overrideDays, Integer cost, Integer postsCollected, Long followers,
		Long postCount, Instant startedAt, Instant endedAt, Instant dueAt) {
}
