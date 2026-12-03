package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.Positive;

/**
 * A Manual Run's scope and optional Tracking Window Override in days. The scope is one of: {@code handleId} alone;
 * {@code brandId} with {@code platform} (one Brand on one Platform); {@code brandId} alone (one Brand on all its
 * Platforms); {@code platform} alone (a whole Platform).
 */
public record ManualRunRequest(Long handleId, Long brandId, String platform, @Positive Integer overrideDays) {
}
