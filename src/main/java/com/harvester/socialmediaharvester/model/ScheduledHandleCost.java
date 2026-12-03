package com.harvester.socialmediaharvester.model;

import java.time.LocalTime;
import java.util.List;

/**
 * A Handle with a Collection Schedule, as slot staggering sees it.
 *
 * @param active whether the Handle gets scheduled runs, so its times take room in the slot plan
 * @param times the Handle's assigned run times
 * @param lastCompletedCost what the Handle's last Completed run cost, or {@code null} when it has none
 */
public record ScheduledHandleCost(long handleId, boolean active, List<LocalTime> times, Long lastCompletedCost) {
}
