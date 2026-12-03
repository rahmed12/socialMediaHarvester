package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.RateLimitResponse;
import com.harvester.socialmediaharvester.model.RateLimitUsage;
import com.harvester.socialmediaharvester.service.RateLimitService;

import reactor.core.publisher.Flux;

/** The Rate Limits screen ({@code /api/rate-limits}), which Operators and Admins read (SecurityConfig). */
@RestController
public class RateLimitController {

	private final RateLimitService rateLimits;

	public RateLimitController(RateLimitService rateLimits) {
		this.rateLimits = rateLimits;
	}

	@GetMapping("/api/rate-limits")
	Flux<RateLimitResponse> list() {
		return rateLimits.usageOfAll().map(RateLimitController::toResponse);
	}

	private static RateLimitResponse toResponse(RateLimitUsage usage) {
		return new RateLimitResponse(usage.platformKey(), usage.platformName(), usage.bucket(), usage.used(),
				usage.cap(),
				usage.reserve(), usage.resetsAt());
	}
}
