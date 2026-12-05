package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.NotBlank;

/** Asks for a whole-Platform purge; {@code confirmation} must be the Platform's name, as typed by the Admin. */
public record PlatformPurgeRequest(@NotBlank String confirmation) {
}
