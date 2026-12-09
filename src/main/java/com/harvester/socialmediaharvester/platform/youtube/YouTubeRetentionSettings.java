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
 * @param plainHandleDays days all of a plain Handle's data, latest Raw Payload too, is kept: YouTube's cap (ADR 0002)
 * @param expiredRevokedDays days before an Expired Authorization becomes Revoked: 21, for YouTube's 30 days (ADR 0005)
 * @param retentionRefreshDays Frozen Post age that triggers a Retention Refresh; under 30 so a late refresh is in time
 */
@ConfigurationProperties(YouTubeRetentionSettings.PREFIX)
@Validated
public record YouTubeRetentionSettings(@Positive int rawPayloadDays, @Positive int normalizedDataDays,
		@NotNull @Positive Integer plainHandleDays, @Positive int expiredRevokedDays,
		@Positive int retentionRefreshDays) {

	public static final String PREFIX = YouTubeSettings.PREFIX + ".retention";
}
