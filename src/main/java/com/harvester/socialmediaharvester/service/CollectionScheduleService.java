package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.exception.InvalidScheduleException;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.HandleSchedule;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.model.ScheduleOverview;
import com.harvester.socialmediaharvester.repository.CollectionScheduleRepository;
import com.harvester.socialmediaharvester.repository.HandleRepository;

import reactor.core.publisher.Mono;

/**
 * Each Handle's own Collection Schedule (ADR 0008): a new Handle gets its Platform's default one, and Admins edit it,
 * along with the Handle's Tracking Window. The next run time is anchored to the clock: it is the schedule's first
 * time after now.
 */
@Service
public class CollectionScheduleService {

	private final CollectionScheduleRepository schedules;
	private final HandleRepository handles;
	private final PlatformRegistry platforms;
	private final Clock clock;

	public CollectionScheduleService(CollectionScheduleRepository schedules, HandleRepository handles,
			PlatformRegistry platforms, Clock clock) {
		this.schedules = schedules;
		this.handles = handles;
		this.platforms = platforms;
		this.clock = clock;
	}

	/** Gives the Handle its Platform's default Collection Schedule, unless it has a schedule already. */
	public Mono<Void> giveDefault(Handle handle) {
		return Mono.defer(() -> {
			CollectionSchedule schedule = platforms.known(handle.platformKey()).scheduling().defaultSchedule();
			return schedules.insertIfAbsent(handle.id(), schedule, nextRunTime(schedule));
		}).then();
	}

	/** The Handle's Schedule tab. Fails with {@link HandleNotFoundException}. */
	public Mono<ScheduleOverview> overviewOf(long handleId) {
		return findHandle(handleId).flatMap(handle -> schedules.find(handleId)
				.switchIfEmpty(Mono.defer(() -> giveDefault(handle).then(schedules.find(handleId))))
				.map(schedule -> overview(handle, schedule)));
	}

	/**
	 * Replaces the Handle's Collection Schedule; its next run is the new schedule's first time from now. Fails with
	 * {@link HandleNotFoundException}, or with {@link InvalidScheduleException} when the schedule would never run.
	 */
	public Mono<ScheduleOverview> save(long handleId, CollectionSchedule schedule) {
		return findHandle(handleId)
				.flatMap(handle -> Mono.fromSupplier(() -> nextRunTime(schedule))
						.flatMap(next -> schedules.save(handleId, schedule, next)))
				.then(overviewOf(handleId));
	}

	/**
	 * Sets the Handle's own Tracking Window, which its later runs read unless a Manual Run's Tracking Window Override
	 * replaces it. Fails with {@link HandleNotFoundException}.
	 */
	public Mono<ScheduleOverview> setTrackingWindow(long handleId, int days) {
		return findHandle(handleId)
				.flatMap(handle -> handles.save(handle.withTrackingWindow(days)))
				.then(overviewOf(handleId));
	}

	private Instant nextRunTime(CollectionSchedule schedule) {
		return schedule.nextAfter(clock.instant())
				.orElseThrow(() -> new InvalidScheduleException("This schedule never runs"));
	}

	private ScheduleOverview overview(Handle handle, HandleSchedule stored) {
		Platform platform = platforms.known(handle.platformKey());
		Instant nextRunAt = handle.status() == HandleStatus.ACTIVE ? stored.nextRunAt() : null;
		return new ScheduleOverview(stored.schedule(), handle.trackingWindowOr(platform.defaultTrackingWindowDays()),
				nextRunAt, stored.schedule().longestGapFrom(clock.instant()));
	}

	private Mono<Handle> findHandle(long handleId) {
		return handles.findNotRemoved(handleId).switchIfEmpty(Mono.error(HandleNotFoundException::new));
	}
}
