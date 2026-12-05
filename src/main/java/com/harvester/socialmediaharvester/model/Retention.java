package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.util.Optional;

/**
 * How long one Platform's data is kept (ADR 0006, 0009), from its settings file. The daily purge applies it.
 *
 * @param rawPayloadDays days a Raw Payload is kept after its fetch, unless it is the latest of its Post or Handle
 * @param normalizedDataDays days Posts with their Metric Snapshots, and Handle Snapshots, are kept after collection
 * @param plainHandleDays the Platform's own cap for plain Handles (YouTube's 30 days, ADR 0002): their Posts, Metric
 *        Snapshots, Handle Snapshots and Raw Payloads, the latest included, go this many days after their last
 *        fetch; {@code null} when the Platform has no such cap
 * @param unavailablePostsDeleted whether the next purge deletes Unavailable Posts (YouTube) rather than keeping them
 *        until the normalized-data cap (Meta)
 * @param expiredRevokedDays days an Expired Authorization stays reconnectable before it becomes Revoked (ADR 0005)
 * @param revokedAuthorizationDataDeleted whether the next purge after an Authorization becomes Revoked deletes the
 *        Private Data fetched under it, and everything else fetched under it before the plain-Handle cap (YouTube,
 *        ADR 0005)
 * @param retentionRefreshDays how old the last fetch of an Authorized Handle's Frozen Post may get before a
 *        Retention Refresh re-fetches it (YouTube, ADR 0009); {@code null} when the Platform has no Retention Refresh
 */
public record Retention(int rawPayloadDays, int normalizedDataDays, Integer plainHandleDays,
		boolean unavailablePostsDeleted, int expiredRevokedDays, boolean revokedAuthorizationDataDeleted,
		Integer retentionRefreshDays) {

	/** A Platform that keeps the data of Revoked Authorizations to its other rules and has no Retention Refresh. */
	public Retention(int rawPayloadDays, int normalizedDataDays, Integer plainHandleDays,
			boolean unavailablePostsDeleted, int expiredRevokedDays) {
		this(rawPayloadDays, normalizedDataDays, plainHandleDays, unavailablePostsDeleted, expiredRevokedDays, false,
				null);
	}

	public Optional<Duration> retentionRefreshAge() {
		return Optional.ofNullable(retentionRefreshDays).map(Duration::ofDays);
	}

	public Duration rawPayloadAge() {
		return Duration.ofDays(rawPayloadDays);
	}

	public Duration normalizedDataAge() {
		return Duration.ofDays(normalizedDataDays);
	}

	public Duration expiredRevokedAge() {
		return Duration.ofDays(expiredRevokedDays);
	}

	public Optional<Duration> plainHandleAge() {
		return Optional.ofNullable(plainHandleDays).map(Duration::ofDays);
	}
}
