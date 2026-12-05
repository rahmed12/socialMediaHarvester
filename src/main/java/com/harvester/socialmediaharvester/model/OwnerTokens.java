package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * The tokens a Platform Login hands over for an Authorization. {@code refreshToken} is null when the Platform gave
 * none. Both print as {@value Secret#MASK}.
 */
public record OwnerTokens(Secret accessToken, Secret refreshToken, Instant accessTokenExpiresAt) {
}
