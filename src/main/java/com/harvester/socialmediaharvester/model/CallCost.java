package com.harvester.socialmediaharvester.model;

/** What one Platform API call cost against the Platform's Rate Limit, in the Platform's own units. */
public record CallCost(String endpoint, int units) {
}
