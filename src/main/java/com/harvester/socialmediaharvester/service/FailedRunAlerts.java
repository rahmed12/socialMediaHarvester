package com.harvester.socialmediaharvester.service;

import java.time.Instant;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.HandleRunState;
import com.harvester.socialmediaharvester.repository.HandleRunStateRepository;

import reactor.core.publisher.Flux;

/** A Handle whose Collection Run Failed, until a later run of it Completes or it is removed. */
@Service
public class FailedRunAlerts implements AlertRule {

	private final HandleRunStateRepository handles;

	public FailedRunAlerts(HandleRunStateRepository handles) {
		this.handles = handles;
	}

	@Override
	public Set<AlertKind> kinds() {
		return Set.of(AlertKind.FAILED_RUN);
	}

	@Override
	public Flux<AlertProblem> problemsAt(Instant now) {
		return handles.findNotRemoved()
				.filter(handle -> handle.failedRunId() != null)
				.map(FailedRunAlerts::problem);
	}

	private static AlertProblem problem(HandleRunState handle) {
		return AlertProblem.ofHandle(AlertKind.FAILED_RUN, handle.handleId(), "Collection Run #"
				+ handle.failedRunId() + " of " + handle.name() + " failed at " + handle.failedAt() + ".");
	}
}
