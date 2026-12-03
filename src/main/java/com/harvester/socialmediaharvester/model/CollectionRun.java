package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * One pass over a Handle that collects every Post within its Tracking Window (GLOSSARY.md).
 *
 * @param trackingWindowDays the window this run reads, counted back from when it started
 * @param cost what the run cost against the Platform's Rate Limit, once it has ended
 * @param postsCollected how many Posts were normalized, once it has ended
 */
@Table("collection_run")
public record CollectionRun(@Id Long id, long handleId, CollectionRunKind kind, CollectionRunStatus status,
		int trackingWindowDays, Integer cost, Integer postsCollected, Instant startedAt, Instant endedAt) {

	public static CollectionRun manualStarted(long handleId, int trackingWindowDays, Instant startedAt) {
		return new CollectionRun(null, handleId, CollectionRunKind.MANUAL, CollectionRunStatus.RUNNING,
				trackingWindowDays, null, null, startedAt, null);
	}

	/** Posts published from this moment on are inside the run's Tracking Window. */
	public Instant trackingWindowStart() {
		return startedAt.minus(Duration.ofDays(trackingWindowDays));
	}

	public CollectionRun ended(CollectionRunStatus outcome, int runCost, int posts, Instant endedAt) {
		return new CollectionRun(id, handleId, kind, outcome, trackingWindowDays, runCost, posts, startedAt, endedAt);
	}

	public CollectionRun failed(Instant endedAt) {
		return new CollectionRun(id, handleId, kind, CollectionRunStatus.FAILED, trackingWindowDays, cost,
				postsCollected, startedAt, endedAt);
	}
}
