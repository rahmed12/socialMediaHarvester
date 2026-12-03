package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

/** A whole-Platform purge waiting for the next daily purge. */
public record PlatformPurgeResponse(String platform, String platformName, Instant requestedAt) {
}
