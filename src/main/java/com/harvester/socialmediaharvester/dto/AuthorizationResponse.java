package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.AuthorizationState;

/**
 * An Authorization on a Handle's Authorization tab: its state, who granted it and when, when it ended, and when a
 * Collection Run last used it successfully ({@code null} before the first time). When it came through a Connect
 * Link of another Brand, {@code keptUnderAnotherBrand} is true and {@code linkBrandName} names that Brand: the
 * Handle kept its own. Never the tokens.
 */
public record AuthorizationResponse(long id, AuthorizationState state, String grantedByUserId, String grantedByName,
		Instant grantedAt, Instant endedAt, Instant lastVerifiedAt, String linkBrandName,
		boolean keptUnderAnotherBrand) {
}
