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

	/** The slot length when a settings file names none. */
	public static final Duration DEFAULT_SLOT_LENGTH = Duration.ofMinutes(10);

	public PlatformScheduling {
		if (maxParallelRuns != null && maxParallelRuns < 1) {
			throw new IllegalArgumentException("max-parallel-runs must be 1 or more, or left empty for no limit");
		}
		if (!SlotPlan.isValidSlotLength(slotLength)) {
			throw new IllegalArgumentException("slot-length must be whole minutes that cut the day evenly");
		}
	}

	/** Scheduling with the default 10-minute slots. */
	public PlatformScheduling(CollectionSchedule defaultSchedule, Integer maxParallelRuns) {
		this(defaultSchedule, maxParallelRuns, DEFAULT_SLOT_LENGTH);
	}

	/** How many runs may run at once, or empty when there is no limit. */
	public OptionalInt parallelRunLimit() {
		return maxParallelRuns == null ? OptionalInt.empty() : OptionalInt.of(maxParallelRuns);
	}
}
