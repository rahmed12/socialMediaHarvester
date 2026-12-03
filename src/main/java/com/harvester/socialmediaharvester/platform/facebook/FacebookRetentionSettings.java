package com.harvester.socialmediaharvester.platform.facebook;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Positive;

/**
 * How long Facebook data is kept, in {@code platforms/facebook.yml} (ADR 0006, 0009). Meta sets no cap of its own on
 * Page data read with our System Credential, so plain Handles follow the same rules as any other, and Unavailable
 * Posts are kept until the normalized-data cap.
 *
 * @param rawPayloadDays days a Raw Payload is kept after its fetch, unless it is the latest of its Post or Handle
 * @param normalizedDataDays days Posts, Metric Snapshots and Handle Snapshots are kept after collection
 * @param expiredRevokedDays days an Expired Authorization stays reconnectable before it becomes Revoked (Meta: 30)
 */
@ConfigurationProperties(FacebookRetentionSettings.PREFIX)
@Validated
public record FacebookRetentionSettings(@Positive int rawPayloadDays, @Positive int normalizedDataDays,
		@Positive int expiredRevokedDays) {

	public static final String PREFIX = FacebookSettings.PREFIX + ".retention";
}
