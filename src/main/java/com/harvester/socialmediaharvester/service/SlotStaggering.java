package com.harvester.socialmediaharvester.service;

import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.ScheduledHandleCost;
import com.harvester.socialmediaharvester.model.SlotBooking;
import com.harvester.socialmediaharvester.model.SlotPlacement;
import com.harvester.socialmediaharvester.model.SlotPlan;
import com.harvester.socialmediaharvester.repository.SlotPlanRepository;

import reactor.core.publisher.Mono;

/**
 * Slot staggering (ADR 0008): places a Handle's schedule times in its Platform's slot plan. A Handle's expected cost
 * is its last Completed run's cost, or the Platform's average for a Handle without one; with no Completed run on
 * the Platform at all, every Handle is expected to cost one unit, so new Handles still spread out. Callers place and
 * save inside one transaction, after {@link SlotPlanRepository#lockPlatform}.
 */
@Service
public class SlotStaggering {

	private static final Logger log = LoggerFactory.getLogger(SlotStaggering.class);

	/** What a Handle is expected to cost while no Handle of its Platform has a Completed run. */
	private static final long COST_WITHOUT_HISTORY = 1;

	private final SlotPlanRepository slotPlans;
	private final PlatformRegistry platforms;

	public SlotStaggering(SlotPlanRepository slotPlans, PlatformRegistry platforms) {
		this.slotPlans = slotPlans;
		this.platforms = platforms;
	}

	/** A new Handle's default schedule, each time at the least busy slot from it on. */
	public Mono<PlacedSchedule> placeNew(Handle handle, CollectionSchedule defaultSchedule) {
		return place(handle, defaultSchedule, true);
	}

	/** An entered schedule, each time moved forward to the first slot with room for the Handle's expected cost. */
	public Mono<PlacedSchedule> placeEdited(Handle handle, CollectionSchedule entered) {
		return place(handle, entered, false);
	}

	private Mono<PlacedSchedule> place(Handle handle, CollectionSchedule schedule, boolean newHandle) {
		Platform platform = platforms.known(handle.platformKey());
		return slotPlans.scheduledHandles(platform.key()).collectList().map(scheduled -> {
			long fallbackCost = averageCost(scheduled);
			List<SlotBooking> bookings = scheduled.stream()
					.filter(other -> other.active() && other.handleId() != handle.id())
					.flatMap(other -> other.times().stream()
							.map(time -> new SlotBooking(time, costOf(other, fallbackCost))))
					.toList();
			long expectedCost = scheduled.stream()
					.filter(own -> own.handleId() == handle.id())
					.findFirst()
					.map(own -> costOf(own, fallbackCost))
					.orElse(fallbackCost);
			SlotPlan plan = new SlotPlan(platform.scheduling().slotLength(), dailyRateLimit(platform), bookings);
			List<SlotPlacement> placements = schedule.times().stream()
					.map(time -> newHandle ? plan.placeNew(time, expectedCost) : plan.placeEdited(time, expectedCost))
					.toList();
			for (SlotPlacement push : placements) {
				if (push.pushed()) {
					log.info("Handle {}: {} UTC pushed to {} UTC, its slot had no room for an expected cost of {}",
							handle.id(), push.requested(), push.assigned(), expectedCost);
				}
			}
			CollectionSchedule assigned = new CollectionSchedule(
					placements.stream().map(SlotPlacement::assigned).toList(), schedule.dayRule());
			return new PlacedSchedule(assigned, placements, expectedCost);
		});
	}

	/** The units the Platform's scheduled runs may use in a day, or empty when the app doesn't count its Rate Limit. */
	private static OptionalLong dailyRateLimit(Platform platform) {
		return platform.countedRateLimit()
				.map(limit -> OptionalLong.of(limit.limitFor(CollectionRunKind.SCHEDULED)))
				.orElseGet(OptionalLong::empty);
	}

	private static long averageCost(List<ScheduledHandleCost> scheduled) {
		List<Long> costs = scheduled.stream()
				.map(ScheduledHandleCost::lastCompletedCost)
				.filter(Objects::nonNull)
				.toList();
		if (costs.isEmpty()) {
			return COST_WITHOUT_HISTORY;
		}
		long total = costs.stream().mapToLong(Long::longValue).sum();
		return Math.ceilDiv(total, costs.size());
	}

	private static long costOf(ScheduledHandleCost handle, long fallbackCost) {
		return handle.lastCompletedCost() == null ? fallbackCost : handle.lastCompletedCost();
	}

	/**
	 * A schedule after slot staggering.
	 *
	 * @param schedule the schedule with its assigned times
	 * @param placements where each time went
	 * @param expectedCost the Handle's expected cost the times were placed with
	 */
	public record PlacedSchedule(CollectionSchedule schedule, List<SlotPlacement> placements, long expectedCost) {
	}
}
