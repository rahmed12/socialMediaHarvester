package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** A Brand on the Brands list, with its Handles per Platform. */
public record BrandSummaryResponse(long id, String name, List<PlatformHandles> platforms) {

	/** A Brand's Handles on one Platform; {@code stopped} Handles show as a problem chip. */
	public record PlatformHandles(String platform, String platformName, long handles, long authorized, long stopped) {
	}
}
