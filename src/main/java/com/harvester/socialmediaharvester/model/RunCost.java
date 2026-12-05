package com.harvester.socialmediaharvester.model;

/** What a Handle's latest Completed Collection Run cost, and over how many days of Tracking Window. */
public record RunCost(long handleId, int cost, int trackingWindowDays) {

	public double costPerDay() {
		return (double) cost / trackingWindowDays;
	}
}
