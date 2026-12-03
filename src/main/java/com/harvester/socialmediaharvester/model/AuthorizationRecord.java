package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * An Authorization as a Handle's Authorization tab lists it: its state, who granted it and when, and the Brand of
 * the Connect Link it came through. {@code linkOfAnotherBrand} is true when that Brand is not the Handle's: the
 * Handle kept its Brand, which staff should know. {@code lastVerifiedAt} is when a Collection Run last used its
 * tokens successfully.
 */
public record AuthorizationRecord(long id, long handleId, AuthorizationState state, String grantedByUserId,
		String grantedByName, Instant grantedAt, Instant endedAt, Instant lastVerifiedAt, String linkBrandName,
		boolean linkOfAnotherBrand) {
}
