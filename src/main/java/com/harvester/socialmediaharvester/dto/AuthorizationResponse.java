package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.AuthorizationState;

/**
 * An Authorization on a Handle's Authorization tab and the Authorizations screen: its Handle with that Handle's
 * Brand and Platform, its state, who granted it and when, when it ended, and when a Collection Run last used it
 * successfully ({@code null} before the first time). {@code revokedAt} is when it became Revoked; while it is Expired,
 * {@code revokesAt} is when it becomes Revoked unless it is reconnected first. When it came through a Connect Link
 * of another Brand, {@code keptUnderAnotherBrand} is true and {@code linkBrandName} names that Brand: the Handle kept
 * its own. {@code canTurnBackOn} is true for a Revoked one that kept its token (a Meta Disconnect): an Admin can turn
 * it back on. Never the tokens.
 */
public record AuthorizationResponse(long id, long handleId, String handleName, long brandId, String brandName,
		String platform, String platformName, AuthorizationState state, String grantedByUserId, String grantedByName,
		Instant grantedAt, Instant endedAt, Instant lastVerifiedAt, Instant revokedAt, Instant revokesAt,
		String linkBrandName, boolean keptUnderAnotherBrand, boolean canTurnBackOn) {
}
