package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.time.LocalTime;

/**
 * A time of a Handle's Collection Schedule that slot staggering pushed to a later slot, because its own had no room
 * for the Handle's expected cost (ADR 0008). It stays recorded while the Handle keeps the assigned time, so the
 * alerts can raise Rate Limit pressure from it.
 *
 * @param expectedCost the Handle's expected cost when it was pushed, in the Platform's Rate Limit units
 */
public record SchedulePush(LocalTime requested, LocalTime assigned, long expectedCost, Instant pushedAt) {
}
