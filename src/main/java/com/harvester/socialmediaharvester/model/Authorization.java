package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * An owner's grant to read Private Data for one Handle. Each grant is a new Authorization; a Handle has at most one
 * Active one. The tokens are stored encrypted ({@code security.TokenEncryptor}) and are never printed.
 * {@code connectLinkId} is the Connect Link it was granted through; {@code lastVerifiedAt} is when a Collection Run
 * last used its tokens successfully, {@code null} before the first time. {@code endedAt} is when it stopped working
 * (Expired, Replaced or Revoked); {@code revokedAt} is when it became Revoked, which for an Expired one comes later.
 */
@Table("handle_authorization")
public record Authorization(@Id Long id, long handleId, AuthorizationState state, String grantedByUserId,
		String grantedByName, Instant grantedAt, Instant endedAt, Long connectLinkId, byte[] accessToken,
		byte[] refreshToken, Instant accessTokenExpiresAt, Instant lastVerifiedAt, Instant revokedAt) {

	/** Whether it has not ended for good: Active, or Expired and so still reconnectable. */
	public boolean isLive() {
		return state == AuthorizationState.ACTIVE || state == AuthorizationState.EXPIRED;
	}

	/**
	 * A newer Authorization took over the Handle: its tokens are wiped and nothing else is deleted. An Expired one
	 * keeps the time it stopped working.
	 */
	public Authorization replacedAt(Instant when) {
		return new Authorization(id, handleId, AuthorizationState.REPLACED, grantedByUserId, grantedByName, grantedAt,
				endedAt == null ? when : endedAt, connectLinkId, null, null, null, lastVerifiedAt, null);
	}

	/**
	 * Consent withdrawn, by the owner or by us: Revoked, tokens wiped. An Expired one keeps the time it stopped
	 * working.
	 */
	public Authorization revokedAt(Instant when) {
		return new Authorization(id, handleId, AuthorizationState.REVOKED, grantedByUserId, grantedByName, grantedAt,
				endedAt == null ? when : endedAt, connectLinkId, null, null, null, lastVerifiedAt, when);
	}

	/**
	 * The Platform stopped accepting its tokens without the owner withdrawing: Expired, tokens kept until it is
	 * Revoked, so it can be reconnected.
	 */
	public Authorization expiredAt(Instant when) {
		return new Authorization(id, handleId, AuthorizationState.EXPIRED, grantedByUserId, grantedByName, grantedAt,
				when, connectLinkId, accessToken, refreshToken, accessTokenExpiresAt, lastVerifiedAt, revokedAt);
	}

	/** A Collection Run used its tokens successfully. */
	public Authorization verifiedAt(Instant when) {
		return new Authorization(id, handleId, state, grantedByUserId, grantedByName, grantedAt, endedAt,
				connectLinkId, accessToken, refreshToken, accessTokenExpiresAt, when, revokedAt);
	}

	/** A refreshed access token, sealed; refreshing it is itself a successful use. */
	public Authorization refreshedAt(Instant when, byte[] newAccessToken, Instant newAccessTokenExpiresAt) {
		return new Authorization(id, handleId, state, grantedByUserId, grantedByName, grantedAt, endedAt,
				connectLinkId, newAccessToken, refreshToken, newAccessTokenExpiresAt, when, revokedAt);
	}

	@Override
	public String toString() {
		return "Authorization[id=" + id + ", handleId=" + handleId + ", state=" + state + ", grantedByUserId="
				+ grantedByUserId + ", grantedAt=" + grantedAt + ", endedAt=" + endedAt + ", lastVerifiedAt="
				+ lastVerifiedAt + ", revokedAt=" + revokedAt + ", tokens=" + Secret.MASK + "]";
	}
}
