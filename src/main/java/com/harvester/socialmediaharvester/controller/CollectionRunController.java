package com.harvester.socialmediaharvester.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.CollectionRunResponse;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunSummary;
import com.harvester.socialmediaharvester.service.CollectionRunService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A Handle's Runs tab ({@code /api/handles/{id}/runs}), which every role reads, and starting a Manual Run on the
 * Handle, which only Operators and Admins may (SecurityConfig).
 */
@RestController
public class CollectionRunController {

	private final CollectionRunService runs;

	public CollectionRunController(CollectionRunService runs) {
		this.runs = runs;
	}

	/** Answers once the run has ended. */
	@PostMapping("/api/handles/{handleId}/runs")
	@ResponseStatus(HttpStatus.CREATED)
	Mono<CollectionRunResponse> startManualRun(@PathVariable long handleId) {
		return runs.startManualRun(handleId).map(CollectionRunController::toResponse);
	}

	@GetMapping("/api/handles/{handleId}/runs")
	Flux<CollectionRunResponse> list(@PathVariable long handleId) {
		return runs.findAllOfHandle(handleId).map(CollectionRunController::toResponse);
	}

	private static CollectionRunResponse toResponse(CollectionRunSummary summary) {
		CollectionRun run = summary.run();
		return new CollectionRunResponse(run.id(), run.handleId(), run.kind(), run.status(), run.trackingWindowDays(),
				run.cost(), run.postsCollected(), summary.followers(), summary.postCount(), run.startedAt(),
				run.endedAt(), run.dueAt());
	}
}
