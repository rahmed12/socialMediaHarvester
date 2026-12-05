package com.harvester.socialmediaharvester.model;

import java.time.LocalTime;

/**
 * One run time already in a Platform's slot plan, taking room for its Handle's expected cost.
 *
 * @param expectedCost the Handle's expected cost in the Platform's Rate Limit units
 */
public record SlotBooking(LocalTime time, long expectedCost) {
}
