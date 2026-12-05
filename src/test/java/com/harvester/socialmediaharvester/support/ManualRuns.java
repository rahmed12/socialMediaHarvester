package com.harvester.socialmediaharvester.support;

import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;

/**
 * Starts Manual Runs through the API, as an Operator's button does, and runs them as the scheduler would: Manual
 * Runs wait in the queue until a Scheduler Wake-up claims them.
 */
public final class ManualRuns {

	private final SchedulerWakeUps scheduler;

	ManualRuns(SchedulerWakeUps scheduler) {
		this.scheduler = scheduler;
	}

	/** Starts a Manual Run on one Handle, then one Scheduler Wake-up; gives the run back ended. */
	public CollectionRun run(WebTestClient client, long handleId) {
		long queued = start(client, Map.of("handleId", handleId)).getFirst().id();
		return scheduler.wakeUp().stream()
				.filter(run -> run.id() == queued)
				.findFirst()
				.orElseThrow(() -> new AssertionError("Manual Run " + queued + " was not claimed"));
	}

	/** Starts a Manual Run with this request body (a scope and an optional Override); gives the runs queued. */
	public static List<QueuedRun> start(WebTestClient client, Map<String, ?> request) {
		return client.post().uri("/api/manual-runs").contentType(MediaType.APPLICATION_JSON).bodyValue(request)
				.exchange()
				.expectStatus().isAccepted()
				.expectBody(new ParameterizedTypeReference<List<QueuedRun>>() {
				})
				.returnResult()
				.getResponseBody();
	}

	/** A run as starting a Manual Run answers it. */
	public record QueuedRun(long id, long handleId, String status, int trackingWindowDays, Integer overrideDays) {
	}
}
