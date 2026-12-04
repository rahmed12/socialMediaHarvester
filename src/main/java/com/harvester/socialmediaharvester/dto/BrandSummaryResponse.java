package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** A Brand on the Brands list, with its Handles per Platform. */
public record BrandSummaryResponse(long id, String name, List<PlatformHandles> platforms) {

	/**
	 * A Brand's Handles on one Platform. Each problem shows as a chip: {@code stopped} Handles, and Handles whose
	 * latest Authorization is Expired ({@code needsReconnect}) or Revoked ({@code revoked}).
	 */
	public record PlatformHandles(String platform, String platformName, long handles, long authorized, long stopped,
			long needsReconnect, long revoked) {
	}
}
