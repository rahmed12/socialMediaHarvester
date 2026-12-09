package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * An Authorization as its Handle's tab and the Authorizations screen list it, without its token.
 * {@code linkOfAnotherBrand}: its Connect Link was another Brand's and the Handle kept its own, which users should see.
 */
public record AuthorizationRecord(long id, long handleId, String handleName, long brandId, String brandName,
		String platformKey, AuthorizationState state, String grantedByUserId, String grantedByName,
		Instant grantedAt, Instant endedAt, Instant lastVerifiedAt, Instant revokedAt, String linkBrandName,
		boolean linkOfAnotherBrand, boolean canTurnBackOn) {
}
