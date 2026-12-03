package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;

/**
 * A Collection Run on the Collection Runs screen, with its Handle, Brand and Platform. {@code overrideDays} is a
 * Manual Run's Tracking Window Override, {@code null} when it reads its Handle's own window.
 */
public record CollectionRunInListResponse(long id, long handleId, String handleName, long brandId, String brandName,
		String platform, String platformName, CollectionRunKind kind, CollectionRunStatus status,
		int trackingWindowDays, Integer overrideDays, Integer cost, Integer postsCollected, Instant dueAt,
		Instant startedAt, Instant endedAt) {
}
