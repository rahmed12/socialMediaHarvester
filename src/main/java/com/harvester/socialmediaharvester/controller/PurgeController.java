package com.harvester.socialmediaharvester.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.DeletionLogEntryResponse;
import com.harvester.socialmediaharvester.dto.PlatformPurgeRequest;
import com.harvester.socialmediaharvester.dto.PlatformPurgeResponse;
import com.harvester.socialmediaharvester.dto.PurgeOverviewResponse;
import com.harvester.socialmediaharvester.dto.PurgeRunResponse;
import com.harvester.socialmediaharvester.model.DeletionLogEntry;
import com.harvester.socialmediaharvester.model.PlatformPurge;
import com.harvester.socialmediaharvester.model.PurgeOverview;
import com.harvester.socialmediaharvester.model.PurgeRun;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.PurgeService;

import jakarta.validation.Valid;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The Deletion Log & purge screen; Admin-only, by the default rule for {@code /api/**} (SecurityConfig). */
@RestController
public class PurgeController {

	private final PurgeService purges;
	private final PlatformRegistry platforms;

	public PurgeController(PurgeService purges, PlatformRegistry platforms) {
		this.purges = purges;
		this.platforms = platforms;
	}

	@GetMapping("/api/purges")
	Mono<PurgeOverviewResponse> overview() {
		return purges.overview().map(this::toResponse);
	}

	@GetMapping("/api/deletion-log")
	Flux<DeletionLogEntryResponse> deletionLog() {
		return purges.latestDeletions().map(this::toResponse);
	}

	/** Asks for a whole-Platform purge; the next daily purge carries it out, so this answers 202. */
	@PostMapping("/api/platforms/{platformKey}/purges")
	@ResponseStatus(HttpStatus.ACCEPTED)
	Mono<PlatformPurgeResponse> requestPlatformPurge(@PathVariable String platformKey,
			@Valid @RequestBody PlatformPurgeRequest request) {
		return purges.requestPlatformPurge(platformKey, request.confirmation()).map(this::toResponse);
	}

	private PurgeOverviewResponse toResponse(PurgeOverview overview) {
		return new PurgeOverviewResponse(overview.lastPurge() == null ? null : toResponse(overview.lastPurge()),
				overview.nextPurgeAt(), overview.recentRuns().stream().map(PurgeController::toResponse).toList(),
				overview.pendingPlatformPurges().stream().map(this::toResponse).toList());
	}

	private PlatformPurgeResponse toResponse(PlatformPurge request) {
		return new PlatformPurgeResponse(request.platformKey(), platforms.displayName(request.platformKey()),
				request.requestedAt());
	}

	private static PurgeRunResponse toResponse(PurgeRun run) {
		return new PurgeRunResponse(run.scheduledFor(), run.status(), run.startedAt(), run.endedAt(), run.failure());
	}

	private DeletionLogEntryResponse toResponse(DeletionLogEntry entry) {
		return new DeletionLogEntryResponse(entry.id(), entry.platformKey(), platforms.displayName(entry.platformKey()),
				entry.scope(), entry.reason(), entry.requestedAt(), entry.completedAt(), entry.deleted().rawPayloads(),
				entry.deleted().posts(), entry.deleted().metricSnapshots(), entry.deleted().handleSnapshots(),
				entry.confirmationCode());
	}
}
