package com.harvester.socialmediaharvester.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.CollectionRunResponse;
import com.harvester.socialmediaharvester.dto.ManualRunEstimateResponse;
import com.harvester.socialmediaharvester.dto.ManualRunRequest;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.ManualRunEstimate;
import com.harvester.socialmediaharvester.service.ManualRunService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import jakarta.validation.Valid;
import reactor.core.publisher.Flux;

/**
 * Starting Manual Runs, and their expected cost before starting; only Operators and Admins may (SecurityConfig).
 * Starting answers at once with the queued runs: the scheduler runs them ahead of scheduled runs.
 */
@RestController
public class ManualRunController {

	private final ManualRunService manualRuns;
	private final PlatformRegistry platforms;

	public ManualRunController(ManualRunService manualRuns, PlatformRegistry platforms) {
		this.manualRuns = manualRuns;
		this.platforms = platforms;
	}

	@PostMapping("/api/manual-runs")
	@ResponseStatus(HttpStatus.ACCEPTED)
	Flux<CollectionRunResponse> start(@Valid @RequestBody ManualRunRequest request) {
		return manualRuns.start(request.handleId(), request.brandId(), request.platform(), request.overrideDays())
				.map(ManualRunController::toResponse);
	}

	@GetMapping("/api/manual-runs/estimate")
	Flux<ManualRunEstimateResponse> estimate(@Valid @ModelAttribute ManualRunRequest request) {
		return manualRuns.estimate(request.handleId(), request.brandId(), request.platform(), request.overrideDays())
				.map(this::toResponse);
	}

	private ManualRunEstimateResponse toResponse(ManualRunEstimate estimate) {
		return new ManualRunEstimateResponse(estimate.platformKey(), platforms.displayName(estimate.platformKey()),
				estimate.handles(), estimate.expectedCost(), estimate.handlesWithoutEstimate(),
				estimate.remainingReserve(), estimate.remainingForManualRuns());
	}

	private static CollectionRunResponse toResponse(CollectionRun run) {
		return new CollectionRunResponse(run.id(), run.handleId(), run.kind(), run.status(), run.trackingWindowDays(),
				run.overrideDays(), run.cost(), run.postsCollected(), null, null, run.startedAt(), run.endedAt(),
				run.dueAt());
	}
}
