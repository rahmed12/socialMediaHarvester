package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * An Authorization as the Authorization tab and the Authorizations screen list it: its Handle with that Handle's
 * Brand and Platform, its state, who granted it and when, and the Brand of the Connect Link it came through.
 * {@code linkOfAnotherBrand} is true when that Brand is not the Handle's: the Handle kept its Brand, which users
 * should know. {@code lastVerifiedAt} is when a Collection Run last used its tokens successfully; {@code endedAt}
 * when it stopped working and {@code revokedAt} when it became Revoked. {@code canTurnBackOn} is true when it is
 * Revoked but kept its token (a Meta Disconnect), never the token itself.
 */
public record AuthorizationRecord(long id, long handleId, String handleName, long brandId, String brandName,
		String platformKey, AuthorizationState state, String grantedByUserId, String grantedByName,
		Instant grantedAt, Instant endedAt, Instant lastVerifiedAt, Instant revokedAt, String linkBrandName,
		boolean linkOfAnotherBrand, boolean canTurnBackOn) {
}
