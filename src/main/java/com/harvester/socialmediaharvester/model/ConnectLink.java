package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * A short-lived link scoped to one Brand, for an account owner's Platform Logins until it expires or is cancelled.
 * Its {@code token} opens it: a bearer credential, so held as a {@link Secret}.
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
