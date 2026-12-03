package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * A short-lived link, scoped to one Brand, through which an account owner runs Platform Logins. {@code token} is
 * the part of its address that opens it; it is never logged. A link works until it expires or is cancelled.
 */
@Table("connect_link")
public record ConnectLink(@Id Long id, String token, long brandId, Instant createdAt, Instant expiresAt,
		Instant cancelledAt) {

	public ConnectLinkState stateAt(Instant now) {
		if (cancelledAt != null) {
			return ConnectLinkState.CANCELLED;
		}
		return now.isBefore(expiresAt) ? ConnectLinkState.USABLE : ConnectLinkState.EXPIRED;
	}

	public ConnectLink cancelledAt(Instant when) {
		return new ConnectLink(id, token, brandId, createdAt, expiresAt, cancelledAt == null ? when : cancelledAt);
	}

	@Override
	public String toString() {
		return "ConnectLink[id=" + id + ", token=" + Secret.MASK + ", brandId=" + brandId + ", expiresAt=" + expiresAt
				+ ", cancelledAt=" + cancelledAt + "]";
	}
}
