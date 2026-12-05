package com.harvester.socialmediaharvester.model;

/**
 * A Brand's Handles on one Platform, removed ones left out: how many there are, how many are Authorized Handles,
 * how many are Stopped Handles, and how many have an Expired (needs reconnect) or Revoked latest Authorization, the
 * same Handles a Handle table badges ({@link AuthorizationBadge}).
 */
public record BrandPlatformCount(long brandId, String platformKey, long handles, long authorized, long stopped,
		long needsReconnect, long revoked) {
}
