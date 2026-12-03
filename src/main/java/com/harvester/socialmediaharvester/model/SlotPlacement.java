package com.harvester.socialmediaharvester.model;

import java.time.LocalTime;

/**
 * Where slot staggering put one time of a Collection Schedule.
 *
 * @param requested the time entered, or the Platform's default time for a new Handle
 * @param assigned the time the Handle's runs fall due at
 * @param pushed whether the time was moved to another slot because its own had no room for the Handle's expected
 *        cost: Rate Limit pressure
 */
public record SlotPlacement(LocalTime requested, LocalTime assigned, boolean pushed) {
}
