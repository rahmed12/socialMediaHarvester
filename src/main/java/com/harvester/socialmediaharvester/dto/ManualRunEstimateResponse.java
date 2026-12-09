package com.harvester.socialmediaharvester.dto;

/**
 * A Manual Run's expected cost on one Platform and today's Rate Limit room left ({@code null} if not counted).
 * {@code handlesWithoutEstimate} have no run to estimate from, so {@code expectedCost} leaves them out.
 */
public record ManualRunEstimateResponse(String platform, String platformName, int handles, int expectedCost,
		int handlesWithoutEstimate, Integer remainingReserve, Integer remainingForManualRuns) {
}
