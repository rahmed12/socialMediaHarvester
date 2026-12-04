package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * A short-lived link, scoped to one Brand, through which an account owner runs Platform Logins. {@code token} is
 * the part of its address that opens it, a bearer credential held as a {@link Secret}. A link works until it
 * expires or is cancelled.
 */
public record ConnectLink(Long id, Secret token, long brandId, Instant createdAt, Instant expiresAt,
		Instant cancelledAt) {

	public ConnectLinkState stateAt(Instant now) {
		if (cancelledAt != null) {
			return ConnectLinkState.CANCELLED;
		}
		return now.isBefore(expiresAt) ? ConnectLinkState.USABLE : ConnectLinkState.EXPIRED;
	}
}
