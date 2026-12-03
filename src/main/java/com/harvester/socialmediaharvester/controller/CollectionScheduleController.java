package com.harvester.socialmediaharvester.controller;

import java.time.LocalTime;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.ScheduleRequest;
import com.harvester.socialmediaharvester.dto.ScheduleResponse;
import com.harvester.socialmediaharvester.dto.TrackingWindowRequest;
import com.harvester.socialmediaharvester.exception.InvalidScheduleException;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.DayRule;
import com.harvester.socialmediaharvester.model.ScheduleOverview;
import com.harvester.socialmediaharvester.service.CollectionScheduleService;

import jakarta.validation.Valid;
import reactor.core.publisher.Mono;

/**
 * A Handle's Schedule tab ({@code /api/handles/{id}/schedule}) with its Tracking Window: every role reads it, only
 * Admins change the schedule or the Tracking Window ({@code /api/handles/{id}/tracking-window}, SecurityConfig).
 * Saved times are placed by slot staggering; there is no way to pin an exact time (ADR 0008).
 */
@RestController
public class CollectionScheduleController {

	private final CollectionScheduleService schedules;

	public CollectionScheduleController(CollectionScheduleService schedules) {
		this.schedules = schedules;
	}

	@GetMapping("/api/handles/{handleId}/schedule")
	Mono<ScheduleResponse> find(@PathVariable long handleId) {
		return schedules.overviewOf(handleId).map(CollectionScheduleController::toResponse);
	}

	/** Saves even when the gap between runs is longer than the Tracking Window; the answer then warns. */
	@PutMapping("/api/handles/{handleId}/schedule")
	Mono<ScheduleResponse> save(@PathVariable long handleId, @Valid @RequestBody ScheduleRequest request) {
		return Mono.fromCallable(() -> toSchedule(request))
				.onErrorMap(IllegalArgumentException.class,
						invalid -> new InvalidScheduleException(invalid.getMessage()))
				.flatMap(schedule -> schedules.save(handleId, schedule))
				.map(CollectionScheduleController::toResponse);
	}

	@PutMapping("/api/handles/{handleId}/tracking-window")
	Mono<ScheduleResponse> setTrackingWindow(@PathVariable long handleId,
			@Valid @RequestBody TrackingWindowRequest request) {
		return schedules.setTrackingWindow(handleId, request.days()).map(CollectionScheduleController::toResponse);
	}

	private static CollectionSchedule toSchedule(ScheduleRequest request) {
		List<LocalTime> times = request.times().stream().map(LocalTime::parse).toList();
		return new CollectionSchedule(times, DayRule.of(request.dayRule(), request.weekdays(), request.monthDays(),
				request.everyDays(), request.startDate()));
	}

	private static ScheduleResponse toResponse(ScheduleOverview overview) {
		CollectionSchedule schedule = overview.schedule();
		List<String> times = schedule.times().stream().map(LocalTime::toString).toList();
		DayRule dayRule = schedule.dayRule();
		return new ScheduleResponse(times, dayRule.kind(),
				dayRule instanceof DayRule.Weekdays weekdays ? weekdays.days().stream().sorted().toList() : null,
				dayRule instanceof DayRule.MonthDays monthDays ? List.copyOf(monthDays.days()) : null,
				dayRule instanceof DayRule.EveryNDays everyNDays ? everyNDays.days() : null,
				dayRule instanceof DayRule.EveryNDays everyNDays ? everyNDays.startDate() : null,
				overview.trackingWindowDays(), overview.nextRunAt(), overview.longestGap().toHours(),
				overview.gapLongerThanTrackingWindow(),
				overview.pushes().stream().map(push -> new ScheduleResponse.PushedTime(push.requested().toString(),
						push.assigned().toString(), push.pushedAt())).toList());
	}
}
