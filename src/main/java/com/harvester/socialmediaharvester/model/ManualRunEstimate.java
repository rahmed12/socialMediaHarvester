package com.harvester.socialmediaharvester.model;

/**
 * What a Manual Run is expected to cost on one Platform, shown before it starts. A Handle's expected cost is its
 * last Completed run's cost per day of window times the days this run reads, or the Platform's average per day for
 * a Handle without one; {@code handlesWithoutEstimate} have neither and are left out of {@code expectedCost}.
 * {@code remainingReserve} and {@code remainingForManualRuns} are {@code null} when the app doesn't count the
 * Platform's Rate Limit.
 *
 * @param remainingReserve how much of the reserve held back for Manual Runs is still unused today
 * @param remainingForManualRuns how many units Manual Runs may still use today, reserve included
 */
public record ManualRunEstimate(String platformKey, int handles, int expectedCost, int handlesWithoutEstimate,
		Integer remainingReserve, Integer remainingForManualRuns) {
}
