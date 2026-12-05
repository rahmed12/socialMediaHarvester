package com.harvester.socialmediaharvester.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.config.AlertProperties;
import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.HandleRunState;
import com.harvester.socialmediaharvester.model.HandleSchedule;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.repository.CollectionScheduleRepository;
import com.harvester.socialmediaharvester.repository.HandleRunStateRepository;

import reactor.core.publisher.Flux;

/**
 * An active Handle with no Completed run for {@code harvester.alerts.stale-after-gaps} times the longest gap between
 * its schedule's run times, counted from its last Completed run, or from when it was added if it never had one. A
 * Stopped Handle has its own alert.
 */
@Service
public class StaleHandleAlerts implements AlertRule {

	private final HandleRunStateRepository handles;
	private final CollectionScheduleRepository schedules;
	private final int staleAfterGaps;

	public StaleHandleAlerts(HandleRunStateRepository handles, CollectionScheduleRepository schedules,
			AlertProperties settings) {
		this.handles = handles;
		this.schedules = schedules;
		this.staleAfterGaps = settings.staleAfterGaps();
	}

	@Override
	public Set<AlertKind> kinds() {
		return Set.of(AlertKind.STALE_HANDLE);
	}

	@Override
	public Flux<AlertProblem> problemsAt(Instant now) {
		return schedules.findOfActiveHandles()
				.collectMap(HandleSchedule::handleId, HandleSchedule::schedule)
				.flatMapMany(scheduleOf -> handles.findNotRemoved()
						.filter(handle -> handle.status() == HandleStatus.ACTIVE)
						.mapNotNull(handle -> problem(handle, scheduleOf, now).orElse(null)));
	}

	private Optional<AlertProblem> problem(HandleRunState handle, Map<Long, CollectionSchedule> scheduleOf,
			Instant now) {
		CollectionSchedule schedule = scheduleOf.get(handle.handleId());
		if (schedule == null) {
			return Optional.empty();
		}
		Instant since = handle.lastCompletedAt() == null ? handle.createdAt() : handle.lastCompletedAt();
		Duration longestGap = schedule.longestGapFrom(since);
		if (longestGap.isZero() || !now.isAfter(since.plus(longestGap.multipliedBy(staleAfterGaps)))) {
			return Optional.empty();
		}
		String sinceWhat = handle.lastCompletedAt() == null ? "since it was added at " + since
				: "since " + since;
		return Optional.of(AlertProblem.ofHandle(AlertKind.STALE_HANDLE, handle.handleId(), handle.name()
				+ " has had no Completed run " + sinceWhat + ", over " + timesInWords()
				+ " the longest gap between its run times (" + inWords(longestGap) + ")."));
	}

	private String timesInWords() {
		return staleAfterGaps == 2 ? "twice" : staleAfterGaps + " times";
	}

	private static String inWords(Duration gap) {
		return gap.toMinutesPart() == 0 ? gap.toHours() + " h" : gap.toMinutes() + " min";
	}
}
