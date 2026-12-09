package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.Positive;

/**
 * A Manual Run's scope and optional Tracking Window Override in days. Scope: {@code handleId}; {@code brandId}
 * with or without {@code platform}; or {@code platform} alone (a whole Platform).
 */
public record ManualRunRequest(Long handleId, Long brandId, String platform, @Positive Integer overrideDays) {
}
