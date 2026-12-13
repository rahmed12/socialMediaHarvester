package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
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
		@NotNull @Positive @Max(value = DEADLINE_DAYS, message = PLAIN_HANDLE_OVER_DEADLINE) Integer plainHandleDays,
		@Positive int expiredRevokedDays,
		@Positive @Max(value = DEADLINE_DAYS - 1, message = REFRESH_NOT_UNDER_DEADLINE) int retentionRefreshDays) {

	public static final String PREFIX = YouTubeSettings.PREFIX + ".retention";

	/** YouTube's API terms: its data is deleted within 30 days (ADR 0002, 0005, 0009). */
	private static final int DEADLINE_DAYS = 30;
	/** A Revoked Authorization's data waits up to a day for the next daily purge (ADR 0009). */
	private static final int PURGE_DELAY_DAYS = 1;
	private static final String DEADLINE = "YouTube's " + DEADLINE_DAYS + "-day deletion deadline";
	private static final String PLAIN_HANDLE_OVER_DEADLINE = "plain-handle-days must be at most " + DEADLINE;
	private static final String REFRESH_NOT_UNDER_DEADLINE = "retention-refresh-days must be under " + DEADLINE;
	private static final String REVOKE_PURGED_AFTER_PLAIN_HANDLE = "expired-revoked-days plus the purge's "
			+ PURGE_DELAY_DAYS + "-day delay must be at most plain-handle-days, so " + DEADLINE + " holds";

	@AssertTrue(message = REVOKE_PURGED_AFTER_PLAIN_HANDLE)
	boolean isRevokedDataPurgedWithinPlainHandleRetention() {
		return plainHandleDays == null || expiredRevokedDays + PURGE_DELAY_DAYS <= plainHandleDays;
	}
}
