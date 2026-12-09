package com.harvester.socialmediaharvester.model;

/**
 * A Brand's Handles on one Platform, removed ones left out, with how many are Authorized, Stopped, or badged
 * ({@link AuthorizationBadge}) as needing reconnect (Expired) or Revoked.
 */
public record BrandPlatformCount(long brandId, String platformKey, long handles, long authorized, long stopped,
		long needsReconnect, long revoked) {
}
