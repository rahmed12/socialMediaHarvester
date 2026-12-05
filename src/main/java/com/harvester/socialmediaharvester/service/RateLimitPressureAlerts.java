package com.harvester.socialmediaharvester.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.HandleRunState;
import com.harvester.socialmediaharvester.model.HandleSchedule;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.model.SchedulePush;
import com.harvester.socialmediaharvester.repository.CollectionScheduleRepository;
import com.harvester.socialmediaharvester.repository.HandleRunStateRepository;
import com.harvester.socialmediaharvester.repository.SlotPlanRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Rate Limit pressure on an active Handle: slot staggering pushed some of its run times to later slots (ADR 0008)
 * and no run of it has Completed since a pushed time first came round, or a Partial run of it is still not followed
 * by a Completed one at the next scheduled time after it ended.
 */
@Service
public class RateLimitPressureAlerts implements AlertRule {

	private final HandleRunStateRepository handles;
	private final CollectionScheduleRepository schedules;
	private final SlotPlanRepository slotPlans;

	public RateLimitPressureAlerts(HandleRunStateRepository handles, CollectionScheduleRepository schedules,
			SlotPlanRepository slotPlans) {
		this.handles = handles;
		this.schedules = schedules;
		this.slotPlans = slotPlans;
	}

	@Override
	public Set<AlertKind> kinds() {
		return Set.of(AlertKind.RATE_LIMIT_PRESSURE);
	}

	@Override
	public Flux<AlertProblem> problemsAt(Instant now) {
		return schedules.findOfActiveHandles()
				.collectMap(HandleSchedule::handleId, HandleSchedule::schedule)
				.flatMapMany(scheduleOf -> handles.findNotRemoved()
						.filter(handle -> handle.status() == HandleStatus.ACTIVE
								&& scheduleOf.containsKey(handle.handleId()))
						.concatMap(handle -> problem(handle, scheduleOf, now)));
	}

	private Mono<AlertProblem> problem(HandleRunState handle, Map<Long, CollectionSchedule> scheduleOf,
			Instant now) {
		CollectionSchedule schedule = scheduleOf.get(handle.handleId());
		return slotPlans.pushesOf(handle.handleId())
				.filter(push -> !completedSincePushedTimeCameRound(push, schedule, handle))
				.collectList()
				.mapNotNull(pushes -> problem(handle, pushes, schedule, now));
	}

	private static AlertProblem problem(HandleRunState handle, List<SchedulePush> pushes,
			CollectionSchedule schedule, Instant now) {
		List<String> pressures = new ArrayList<>();
		if (!pushes.isEmpty()) {
			pressures.add("run times pushed to later slots for lack of room in the Rate Limit ("
					+ pushes.stream().map(RateLimitPressureAlerts::describe).collect(Collectors.joining(", "))
					+ ")");
		}
		partialRunOverdue(handle, schedule, now)
				.ifPresent(pressures::add);
		if (pressures.isEmpty()) {
			return null;
		}
		return AlertProblem.ofHandle(AlertKind.RATE_LIMIT_PRESSURE, handle.handleId(),
				"Rate Limit pressure on " + handle.name() + ": " + String.join("; ", pressures) + ".");
	}

	private static Optional<String> partialRunOverdue(HandleRunState handle, CollectionSchedule schedule,
			Instant now) {
		if (handle.partialRunId() == null) {
			return Optional.empty();
		}
		return schedule.nextAfter(handle.partialEndedAt())
				.filter(nextRunTime -> !now.isBefore(nextRunTime))
				.map(nextRunTime -> "Partial run #" + handle.partialRunId() + " still not completed by the next "
						+ "scheduled time, " + nextRunTime);
	}

	/**
	 * Whether a run of the Handle Completed once the pushed time first came round after the push: the Rate Limit
	 * had room for the Handle at its new time, so the push no longer needs attention.
	 */
	private static boolean completedSincePushedTimeCameRound(SchedulePush push, CollectionSchedule schedule,
			HandleRunState handle) {
		if (handle.lastCompletedAt() == null) {
			return false;
		}
		return new CollectionSchedule(List.of(push.assigned()), schedule.dayRule()).nextAfter(push.pushedAt())
				.filter(pushedRunTime -> !handle.lastCompletedAt().isBefore(pushedRunTime))
				.isPresent();
	}

	private static String describe(SchedulePush push) {
		return push.requested() + " UTC moved to " + push.assigned() + " UTC";
	}
}
