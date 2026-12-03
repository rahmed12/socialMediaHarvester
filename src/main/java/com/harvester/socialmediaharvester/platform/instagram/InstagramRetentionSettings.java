package com.harvester.socialmediaharvester.platform.instagram;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Positive;

/**
 * How long Instagram data is kept, in {@code platforms/instagram.yml} (ADR 0006, 0009). Meta sets no cap of its own
 * on Public Data read through Business Discovery, so plain Handles follow the same rules as any other.
 *
 * @param rawPayloadDays days a Raw Payload is kept after its fetch, unless it is the latest of its Post or Handle
 * @param normalizedDataDays days Posts, Metric Snapshots and Handle Snapshots are kept after collection
 * @param expiredRevokedDays days an Expired Authorization stays reconnectable before it becomes Revoked (Meta: 30)
 */
@ConfigurationProperties(InstagramRetentionSettings.PREFIX)
@Validated
public record InstagramRetentionSettings(@Positive int rawPayloadDays, @Positive int normalizedDataDays,
		@Positive int expiredRevokedDays) {

	public static final String PREFIX = InstagramSettings.PREFIX + ".retention";
}
