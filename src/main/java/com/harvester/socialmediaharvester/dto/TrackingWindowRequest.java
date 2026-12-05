package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** A Handle's own Tracking Window in days. */
public record TrackingWindowRequest(@NotNull @Positive Integer days) {
}
