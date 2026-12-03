package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;

/**
 * A Collection Run with what it collected: Posts normalized, and the account counts it recorded ({@code null}
 * when not given). A run waiting in the queue has no {@code startedAt} yet; {@code dueAt} is when it fell due.
 * {@code overrideDays} is a Manual Run's Tracking Window Override, {@code null} when it reads its Handle's window.
 */
public record CollectionRunResponse(long id, long handleId, CollectionRunKind kind, CollectionRunStatus status,
		int trackingWindowDays, Integer overrideDays, Integer cost, Integer postsCollected, Long followers,
		Long postCount, Instant startedAt, Instant endedAt, Instant dueAt) {
}
