package com.harvester.socialmediaharvester.model;

import java.util.OptionalInt;

/**
 * How a Platform's Collection Runs are scheduled, from its settings file.
 *
 * @param defaultSchedule the Collection Schedule a new Handle on the Platform gets
 * @param maxParallelRuns how many of the Platform's runs may run at once; {@code null} for no limit
 */
public record PlatformScheduling(CollectionSchedule defaultSchedule, Integer maxParallelRuns) {

	public PlatformScheduling {
		if (maxParallelRuns != null && maxParallelRuns < 1) {
			throw new IllegalArgumentException("max-parallel-runs must be 1 or more, or left empty for no limit");
		}
	}

	/** How many runs may run at once, or empty when there is no limit. */
	public OptionalInt parallelRunLimit() {
		return maxParallelRuns == null ? OptionalInt.empty() : OptionalInt.of(maxParallelRuns);
	}
}
