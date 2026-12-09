package com.harvester.socialmediaharvester.model;

/**
 * A Manual Run's expected cost on one Platform, shown before it starts: per Handle, its last Completed run's cost per
 * window day (else the Platform's average) times this run's days. Room fields are {@code null} if uncounted.
 *
 * @param handlesWithoutEstimate Handles with neither estimate, left out of {@code expectedCost}
 * @param remainingReserve the reserve held back for Manual Runs still unused today
 * @param remainingForManualRuns units Manual Runs may still use today, reserve included
 */
public record ManualRunEstimate(String platformKey, int handles, int expectedCost, int handlesWithoutEstimate,
		Integer remainingReserve, Integer remainingForManualRuns) {
}
