package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.OptionalLong;

/**
 * One Platform's day cut into slots, each owning an even share of the Rate Limit scheduled runs may use in a day (ADR
 * 0008). Room is measured in expected cost, not in Handles, since one big Handle can cost as much as ten small ones.
 * Every run time counts in its slot every day, whatever its day rule: the plan errs towards spreading too much.
 * Placing a time books it, so a schedule's later times see the room its earlier ones took.
 */
public final class SlotPlan {

	private static final long MINUTES_PER_DAY = Duration.ofDays(1).toMinutes();

	private final long slotMinutes;
	private final OptionalLong dailyRateLimit;
	private final long[] load;

	/**
	 * @param slotLength whole minutes that cut the day evenly
	 * @param dailyRateLimit the units scheduled runs may use in a day, or empty when the Platform's Rate Limit isn't
	 *        counted: then every time fits, and only new Handles are spread out
	 * @param bookings the run times already in the plan
	 */
	public SlotPlan(Duration slotLength, OptionalLong dailyRateLimit, List<SlotBooking> bookings) {
		if (!isValidSlotLength(slotLength)) {
			throw new IllegalArgumentException("The slot length must be whole minutes that cut the day evenly");
		}
		this.slotMinutes = slotLength.toMinutes();
		this.dailyRateLimit = dailyRateLimit;
		this.load = new long[(int) (MINUTES_PER_DAY / slotMinutes)];
		bookings.forEach(booking -> load[slotOf(booking.time())] += booking.expectedCost());
	}

	/** Whether the length is whole minutes, from one minute to a day, that cut the day evenly. */
	public static boolean isValidSlotLength(Duration slotLength) {
		return slotLength != null && !slotLength.isNegative() && slotLength.toSecondsPart() == 0
				&& slotLength.toNanosPart() == 0 && slotLength.toMinutes() >= 1
				&& MINUTES_PER_DAY % slotLength.toMinutes() == 0;
	}

	/**
	 * Places an entered time: it keeps its minute when its slot has room for the cost, else it moves forward to the
	 * start of the first slot that has room or, when none has, of the least busy slot.
	 */
	public SlotPlacement placeEdited(LocalTime requested, long expectedCost) {
		int own = slotOf(requested);
		for (int step = 0; step < load.length; step++) {
			int slot = (own + step) % load.length;
			if (fits(slot, expectedCost)) {
				return book(requested, slot, expectedCost, step > 0);
			}
		}
		return book(requested, leastBusyFrom(own), expectedCost, true);
	}

	/**
	 * Places a new Handle's default time at the least busy slot, the first one from the default time on when several
	 * are. It counts as pushed only when the default time's own slot had no room for the cost.
	 */
	public SlotPlacement placeNew(LocalTime defaultTime, long expectedCost) {
		int own = slotOf(defaultTime);
		return book(defaultTime, leastBusyFrom(own), expectedCost, !fits(own, expectedCost));
	}

	private SlotPlacement book(LocalTime requested, int slot, long expectedCost, boolean ownSlotWasFull) {
		int own = slotOf(requested);
		load[slot] += expectedCost;
		LocalTime assigned = slot == own ? requested : LocalTime.MIDNIGHT.plusMinutes(slot * slotMinutes);
		return new SlotPlacement(requested, assigned, slot != own && ownSlotWasFull);
	}

	/** Whether the slot's share of the Rate Limit has room for the cost: load + cost <= daily Rate Limit / slots. */
	private boolean fits(int slot, long expectedCost) {
		return dailyRateLimit.isEmpty() || (load[slot] + expectedCost) * load.length <= dailyRateLimit.getAsLong();
	}

	private int leastBusyFrom(int first) {
		int leastBusy = first;
		for (int step = 1; step < load.length; step++) {
			int slot = (first + step) % load.length;
			if (load[slot] < load[leastBusy]) {
				leastBusy = slot;
			}
		}
		return leastBusy;
	}

	private int slotOf(LocalTime time) {
		return (int) ((time.getHour() * 60L + time.getMinute()) / slotMinutes);
	}
}
