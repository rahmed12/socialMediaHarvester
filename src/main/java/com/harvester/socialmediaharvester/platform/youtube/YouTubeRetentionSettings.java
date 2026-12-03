package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * How long YouTube data is kept, in {@code platforms/youtube.yml} (ADR 0002, 0006, 0009).
 *
 * @param rawPayloadDays days a Raw Payload is kept after its fetch, unless it is the latest of its Post or Handle
 * @param normalizedDataDays days Posts, Metric Snapshots and Handle Snapshots are kept after collection
 * @param plainHandleDays days all data of a plain Handle is kept after its last fetch, the latest Raw Payload
 *        included: YouTube's 30-day cap, which an audited use case could raise
 * @param expiredRevokedDays days an Expired Authorization stays reconnectable before it becomes Revoked: 21, so the
 *        next purge deletes its Private Data within YouTube's 30-day deadline
 * @param retentionRefreshDays how old the last fetch of an Authorized Handle's Frozen Post gets before a Retention
 *        Refresh re-fetches it: less than YouTube's 30 days, so a refresh held back by Collection Runs or the Rate
 *        Limit still comes in time
 */
@ConfigurationProperties(YouTubeRetentionSettings.PREFIX)
@Validated
public record YouTubeRetentionSettings(@Positive int rawPayloadDays, @Positive int normalizedDataDays,
		@NotNull @Positive Integer plainHandleDays, @Positive int expiredRevokedDays,
		@Positive int retentionRefreshDays) {

	public static final String PREFIX = YouTubeSettings.PREFIX + ".retention";
}
