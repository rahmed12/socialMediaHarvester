package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.PlatformFlagResponse;
import com.harvester.socialmediaharvester.dto.RateLimitResponse;
import com.harvester.socialmediaharvester.model.PlatformFlagOf;
import com.harvester.socialmediaharvester.model.RateLimitUsage;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.RateLimitService;

import reactor.core.publisher.Flux;

/**
 * The Rate Limits screen ({@code /api/rate-limits}) and the Platform switches shown on it
 * ({@code /api/rate-limits/flags}), which Operators and Admins read (SecurityConfig).
 */
@RestController
public class RateLimitController {

	private final RateLimitService rateLimits;
	private final PlatformRegistry platforms;

	public RateLimitController(RateLimitService rateLimits, PlatformRegistry platforms) {
		this.rateLimits = rateLimits;
		this.platforms = platforms;
	}

	@GetMapping("/api/rate-limits")
	Flux<RateLimitResponse> list() {
		return rateLimits.usageOfAll().map(RateLimitController::toResponse);
	}

	@GetMapping("/api/rate-limits/flags")
	Flux<PlatformFlagResponse> flags() {
		return Flux.defer(() -> Flux.fromIterable(platforms.flagsOfAll())).map(RateLimitController::toResponse);
	}

	private static RateLimitResponse toResponse(RateLimitUsage usage) {
		return new RateLimitResponse(usage.platformKey(), usage.platformName(), usage.bucket(), usage.used(),
				usage.cap(), usage.reserve(), usage.resetsAt());
	}

	private static PlatformFlagResponse toResponse(PlatformFlagOf flag) {
		return new PlatformFlagResponse(flag.platformKey(), flag.platformName(), flag.flag().setting(),
				flag.flag().meaning(), flag.flag().on());
	}
}
