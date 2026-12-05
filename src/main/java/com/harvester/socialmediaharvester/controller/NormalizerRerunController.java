package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.NormalizerRerunResponse;
import com.harvester.socialmediaharvester.model.NormalizerRerun;
import com.harvester.socialmediaharvester.service.NormalizerRerunService;

import reactor.core.publisher.Mono;

/**
 * Re-running the Normalizer over the Raw Payloads that remain, per Handle or per Platform; Admin-only, like every
 * {@code /api/**} path without its own rule (SecurityConfig). Each answers once the re-run has ended.
 */
@RestController
public class NormalizerRerunController {

	private final NormalizerRerunService reruns;

	public NormalizerRerunController(NormalizerRerunService reruns) {
		this.reruns = reruns;
	}

	@PostMapping("/api/handles/{handleId}/normalizer-reruns")
	Mono<NormalizerRerunResponse> rerunForHandle(@PathVariable long handleId) {
		return reruns.rerunForHandle(handleId).map(NormalizerRerunController::toResponse);
	}

	@PostMapping("/api/platforms/{platformKey}/normalizer-reruns")
	Mono<NormalizerRerunResponse> rerunForPlatform(@PathVariable String platformKey) {
		return reruns.rerunForPlatform(platformKey).map(NormalizerRerunController::toResponse);
	}

	private static NormalizerRerunResponse toResponse(NormalizerRerun rerun) {
		return new NormalizerRerunResponse(rerun.rawPayloads(), rerun.posts(), rerun.metricSnapshots(),
				rerun.handleSnapshots());
	}
}
