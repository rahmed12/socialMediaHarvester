package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.CollectionRunInListResponse;
import com.harvester.socialmediaharvester.dto.CollectionRunResponse;
import com.harvester.socialmediaharvester.dto.CollectionRunsResponse;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunInList;
import com.harvester.socialmediaharvester.model.CollectionRunSummary;
import com.harvester.socialmediaharvester.service.CollectionRunService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A Handle's Runs tab ({@code /api/handles/{id}/runs}), which every role reads, and the Collection Runs screen
 * ({@code /api/collection-runs}), which only Operators and Admins may read (SecurityConfig).
 */
@RestController
public class CollectionRunController {

	private final CollectionRunService runs;
	private final PlatformRegistry platforms;

	public CollectionRunController(CollectionRunService runs, PlatformRegistry platforms) {
		this.runs = runs;
		this.platforms = platforms;
	}

	@GetMapping("/api/handles/{handleId}/runs")
	Flux<CollectionRunResponse> list(@PathVariable long handleId) {
		return runs.findAllOfHandle(handleId).map(CollectionRunController::toResponse);
	}

	@GetMapping("/api/collection-runs")
	Mono<CollectionRunsResponse> queueAndRecent() {
		return runs.queueAndRecent().map(overview -> new CollectionRunsResponse(
				overview.queued().stream().map(this::toResponse).toList(),
				overview.recent().stream().map(this::toResponse).toList()));
	}

	private CollectionRunInListResponse toResponse(CollectionRunInList listed) {
		CollectionRun run = listed.run();
		return new CollectionRunInListResponse(run.id(), run.handleId(), listed.handleName(), listed.brandId(),
				listed.brandName(), listed.platformKey(), platforms.displayName(listed.platformKey()), run.kind(),
				run.status(), run.trackingWindowDays(), run.overrideDays(), run.cost(), run.postsCollected(),
				run.dueAt(), run.startedAt(), run.endedAt());
	}

	private static CollectionRunResponse toResponse(CollectionRunSummary summary) {
		CollectionRun run = summary.run();
		return new CollectionRunResponse(run.id(), run.handleId(), run.kind(), run.status(), run.trackingWindowDays(),
				run.overrideDays(), run.cost(), run.postsCollected(), summary.followers(), summary.postCount(),
				run.startedAt(), run.endedAt(), run.dueAt());
	}
}
