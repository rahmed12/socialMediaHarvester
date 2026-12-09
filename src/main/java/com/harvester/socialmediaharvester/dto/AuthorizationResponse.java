package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.AuthorizationState;

/**
 * An Authorization as its Handle's tab and the Authorizations screen show it; never the tokens.
 * {@code keptUnderAnotherBrand}: it came through another Brand's Connect Link and the Handle kept its own Brand.
 */
public record AuthorizationResponse(long id, long handleId, String handleName, long brandId, String brandName,
		String platform, String platformName, AuthorizationState state, String grantedByUserId, String grantedByName,
		Instant grantedAt, Instant endedAt, Instant lastVerifiedAt, Instant revokedAt, Instant revokesAt,
		String linkBrandName, boolean keptUnderAnotherBrand, boolean canTurnBackOn) {
}
