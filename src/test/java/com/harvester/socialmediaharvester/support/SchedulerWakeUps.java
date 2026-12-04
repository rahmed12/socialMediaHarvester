package com.harvester.socialmediaharvester.support;

import java.util.List;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.service.CollectionScheduler;

/**
 * Drives the scheduler by hand, as its job would on every Scheduler Wake-up (the test profile switches the job off):
 * move the {@link TestClock}, then {@link #wakeUp()}.
 */
public final class SchedulerWakeUps {

	private final CollectionScheduler scheduler;

	SchedulerWakeUps(CollectionScheduler scheduler) {
		this.scheduler = scheduler;
	}

	/**
	 * Queues what fell due, claims what may start and runs the claimed runs to their end; gives them back ended. Runs
	 * them one after another, since the {@link PlatformApiStub} answers in arrival order whatever the path.
	 */
	public List<CollectionRun> wakeUp() {
		// Blocks on the JUnit thread.
		return scheduler.queueAndClaim().concatMap(scheduler::run).collectList().block();
	}
}
