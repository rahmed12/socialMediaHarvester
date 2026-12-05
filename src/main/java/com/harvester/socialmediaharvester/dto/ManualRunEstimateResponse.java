package com.harvester.socialmediaharvester.dto;

/**
 * A Manual Run's expected cost on one Platform, and the Rate Limit room left for it today ({@code null} when the
 * app doesn't count the Platform's Rate Limit). {@code handlesWithoutEstimate} have no run to estimate from and are
 * left out of {@code expectedCost}.
 */
public record ManualRunEstimateResponse(String platform, String platformName, int handles, int expectedCost,
		int handlesWithoutEstimate, Integer remainingReserve, Integer remainingForManualRuns) {
}
