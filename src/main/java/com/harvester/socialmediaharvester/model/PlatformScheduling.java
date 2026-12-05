package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.util.OptionalInt;

/**
 * How a Platform's Collection Runs are scheduled, from its settings file.
 *
 * @param defaultSchedule the Collection Schedule a new Handle on the Platform gets
 * @param maxParallelRuns how many of the Platform's runs may run at once; {@code null} for no limit
 * @param slotLength the slots slot staggering cuts the Platform's day into (ADR 0008): whole minutes that cut the
 *        day evenly
 */
public record PlatformScheduling(CollectionSchedule defaultSchedule, Integer maxParallelRuns, Duration slotLength) {

	public PlatformScheduling {
		if (maxParallelRuns != null && maxParallelRuns < 1) {
			throw new IllegalArgumentException("max-parallel-runs must be 1 or more, or left empty for no limit");
		}
		if (!SlotPlan.isValidSlotLength(slotLength)) {
			throw new IllegalArgumentException("slot-length must be whole minutes that cut the day evenly");
		}
	}

	/** How many runs may run at once, or empty when there is no limit. */
	public OptionalInt parallelRunLimit() {
		return maxParallelRuns == null ? OptionalInt.empty() : OptionalInt.of(maxParallelRuns);
	}
}
