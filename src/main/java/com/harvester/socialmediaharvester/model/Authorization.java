package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * An owner's grant to read Private Data for one Handle. Each grant is a new Authorization; a Handle has at most one
 * Active one. The tokens are stored encrypted ({@code security.TokenEncryptor}) and are never printed.
 * {@code connectLinkId} is the Connect Link it was granted through.
 */
@Table("handle_authorization")
public record Authorization(@Id Long id, long handleId, AuthorizationState state, String grantedByUserId,
		String grantedByName, Instant grantedAt, Instant endedAt, Long connectLinkId, byte[] accessToken,
		byte[] refreshToken, Instant accessTokenExpiresAt) {

	/** A newer Authorization took over the Handle: its tokens are wiped and nothing else is deleted. */
	public Authorization replacedAt(Instant when) {
		return new Authorization(id, handleId, AuthorizationState.REPLACED, grantedByUserId, grantedByName, grantedAt,
				when, connectLinkId, null, null, null);
	}

	@Override
	public String toString() {
		return "Authorization[id=" + id + ", handleId=" + handleId + ", state=" + state + ", grantedByUserId="
				+ grantedByUserId + ", grantedAt=" + grantedAt + ", endedAt=" + endedAt + ", tokens=" + Secret.MASK
				+ "]";
	}
}
