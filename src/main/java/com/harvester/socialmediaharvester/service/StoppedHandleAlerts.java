package com.harvester.socialmediaharvester.service;

import java.time.Instant;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.repository.HandleRunStateRepository;

import reactor.core.publisher.Flux;

/** A Stopped Handle, until it is restarted or removed. */
@Service
public class StoppedHandleAlerts implements AlertRule {

	private final HandleRunStateRepository handles;

	public StoppedHandleAlerts(HandleRunStateRepository handles) {
		this.handles = handles;
	}

	@Override
	public Set<AlertKind> kinds() {
		return Set.of(AlertKind.STOPPED_HANDLE);
	}

	@Override
	public Flux<AlertProblem> problemsAt(Instant now) {
		return handles.findNotRemoved()
				.filter(handle -> handle.status() == HandleStatus.STOPPED)
				.map(handle -> AlertProblem.ofHandle(AlertKind.STOPPED_HANDLE, handle.handleId(),
						handle.name() + " is a Stopped Handle: its Platform reported a lasting problem with the "
								+ "account. Restart it once the account is fixed."));
	}
}
