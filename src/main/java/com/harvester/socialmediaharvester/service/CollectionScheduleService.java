package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.exception.InvalidScheduleException;
import com.harvester.socialmediaharvester.exception.InvalidScheduleException.Reason;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.DayRule;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.HandleSchedule;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.model.ScheduleDraft;
import com.harvester.socialmediaharvester.model.ScheduleOverview;
import com.harvester.socialmediaharvester.model.SchedulePush;
import com.harvester.socialmediaharvester.repository.CollectionScheduleRepository;
import com.harvester.socialmediaharvester.repository.HandleRepository;
import com.harvester.socialmediaharvester.repository.SlotPlanRepository;
import com.harvester.socialmediaharvester.service.SlotStaggering.PlacedSchedule;

import reactor.core.publisher.Mono;

/**
 * Each Handle's own Collection Schedule (ADR 0008): a new Handle gets its Platform's default one, and Admins edit it,
 * along with the Handle's Tracking Window. The next run time is anchored to the clock: it is the schedule's first
 * time after now. Times are placed by slot staggering first, so a Handle's runs fall due at its assigned times, not
 * always at the times entered.
 */
@Service
public class CollectionScheduleService {

	private final CollectionScheduleRepository schedules;
	private final HandleRepository handles;
	private final PlatformRegistry platforms;
	private final SlotStaggering staggering;
	private final SlotPlanRepository slotPlans;
	private final TransactionalOperator transactions;
	private final Clock clock;

	public CollectionScheduleService(CollectionScheduleRepository schedules, HandleRepository handles,
			PlatformRegistry platforms, SlotStaggering staggering, SlotPlanRepository slotPlans,
			TransactionalOperator transactions, Clock clock) {
		this.schedules = schedules;
		this.handles = handles;
		this.platforms = platforms;
		this.staggering = staggering;
		this.slotPlans = slotPlans;
		this.transactions = transactions;
		this.clock = clock;
	}

	/**
	 * Gives the Handle its Platform's default Collection Schedule, placed at the least busy slots, unless it has a
	 * schedule already.
	 */
	public Mono<Void> giveDefault(Handle handle) {
		Mono<Void> given = slotPlans.lockPlatform(handle.platformKey())
				.then(schedules.find(handle.id()).hasElement())
				.filter(hasSchedule -> !hasSchedule)
				.flatMap(none -> Mono.defer(() -> staggering.placeNew(handle,
						platforms.known(handle.platformKey()).scheduling().defaultSchedule())))
				.flatMap(placed -> schedules.insertIfAbsent(handle.id(), placed.schedule(),
						nextRunTime(placed.schedule())).then(recordPushes(handle, placed)));
		return transactions.transactional(given);
	}

	/** The Handle's Schedule tab. Fails with {@link HandleNotFoundException}. */
	public Mono<ScheduleOverview> overviewOf(long handleId) {
		return findHandle(handleId).flatMap(handle -> schedules.find(handleId)
				.switchIfEmpty(Mono.defer(() -> giveDefault(handle).then(schedules.find(handleId))))
				.flatMap(schedule -> slotPlans.pushesOf(handleId).collectList()
						.map(pushes -> overview(handle, schedule, pushes))));
	}

	/**
	 * Replaces the Handle's Collection Schedule with the one entered; its next run is the new schedule's first time
	 * from now. Fails with {@link HandleNotFoundException}, or with {@link InvalidScheduleException} when the entry
	 * misses what its day rule needs or the schedule would never run.
	 */
	public Mono<ScheduleOverview> save(long handleId, ScheduleDraft draft) {
		return Mono.fromCallable(() -> scheduleOf(draft))
				.flatMap(schedule -> save(handleId, schedule));
	}

	private Mono<ScheduleOverview> save(long handleId, CollectionSchedule schedule) {
		return findHandle(handleId)
				.flatMap(handle -> transactions.transactional(slotPlans.lockPlatform(handle.platformKey())
						.then(staggering.placeEdited(handle, schedule))
						.flatMap(placed -> Mono.fromSupplier(() -> nextRunTime(placed.schedule()))
								.flatMap(next -> schedules.save(handleId, placed.schedule(), next))
								.then(recordPushes(handle, placed)))))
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

	/**
	 * The schedule entered, once it has times and everything its day rule needs; the checks name the reason before
	 * the model's own checks could refuse it.
	 */
	private static CollectionSchedule scheduleOf(ScheduleDraft draft) {
		Optional<Reason> problem = problemWith(draft);
		if (problem.isPresent()) {
			throw new InvalidScheduleException(problem.get());
		}
		List<LocalTime> times = draft.times().stream().map(LocalTime::parse).toList();
		return new CollectionSchedule(times, DayRule.of(draft.dayRule(), draft.weekdays(), draft.monthDays(),
				draft.everyDays(), draft.startDate()));
	}

	private static Optional<Reason> problemWith(ScheduleDraft draft) {
		if (draft.times() == null || draft.times().isEmpty()) {
			return Optional.of(Reason.NO_TIMES);
		}
		if (draft.dayRule() == null) {
			return Optional.of(Reason.NO_DAY_RULE);
		}
		return switch (draft.dayRule()) {
			case EVERY_DAY -> Optional.empty();
			case WEEKDAYS -> draft.weekdays() == null || draft.weekdays().isEmpty() ? Optional.of(Reason.NO_WEEKDAYS)
					: Optional.empty();
			case MONTH_DAYS -> monthDaysInRange(draft.monthDays()) ? Optional.empty()
					: Optional.of(Reason.MONTH_DAYS_OUT_OF_RANGE);
			case EVERY_N_DAYS -> everyNDaysProblem(draft.everyDays(), draft.startDate());
		};
	}

	private static boolean monthDaysInRange(List<Integer> days) {
		return days != null && !days.isEmpty() && days.stream().allMatch(day -> day >= 1 && day <= 31);
	}

	private static Optional<Reason> everyNDaysProblem(Integer days, LocalDate startDate) {
		if (days == null || days < 1 || days > DayRule.MOST_DAYS_APART) {
			return Optional.of(Reason.EVERY_N_DAYS_OUT_OF_RANGE);
		}
		return startDate == null ? Optional.of(Reason.NO_START_DATE) : Optional.empty();
	}

	private Mono<Void> recordPushes(Handle handle, PlacedSchedule placed) {
		return Mono.defer(() -> slotPlans.recordPushes(handle.id(), placed.schedule(), placed.placements(),
				placed.expectedCost(), clock.instant()));
	}

	private Instant nextRunTime(CollectionSchedule schedule) {
		return schedule.nextAfter(clock.instant())
				.orElseThrow(() -> new InvalidScheduleException(Reason.NEVER_RUNS));
	}

	private ScheduleOverview overview(Handle handle, HandleSchedule stored, List<SchedulePush> pushes) {
		Platform platform = platforms.known(handle.platformKey());
		Instant nextRunAt = handle.status() == HandleStatus.ACTIVE ? stored.nextRunAt() : null;
		return new ScheduleOverview(stored.schedule(), handle.trackingWindowOr(platform.defaultTrackingWindowDays()),
				nextRunAt, stored.schedule().longestGapFrom(clock.instant()), pushes);
	}

	private Mono<Handle> findHandle(long handleId) {
		return handles.findNotRemoved(handleId).switchIfEmpty(Mono.error(HandleNotFoundException::new));
	}
}
