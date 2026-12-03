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
 */
public record Retention(int rawPayloadDays, int normalizedDataDays, Integer plainHandleDays,
		boolean unavailablePostsDeleted, int expiredRevokedDays) {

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
