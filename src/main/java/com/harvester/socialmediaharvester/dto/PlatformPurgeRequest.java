package com.harvester.socialmediaharvester.dto;

/** Asks for a whole-Platform purge; {@code confirmation} must be the Platform's name, as typed by the Admin. */
public record PlatformPurgeRequest(String confirmation) {
}
