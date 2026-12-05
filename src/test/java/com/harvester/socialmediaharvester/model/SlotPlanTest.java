package com.harvester.socialmediaharvester.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.OptionalLong;

import org.junit.jupiter.api.Test;

/**
 * Slot staggering (ADR 0008): the day is cut into slots, each owning an even share of the Platform's daily Rate Limit.
 * Here 10-minute slots share 1,440 units, so each slot owns 10.
 */
class SlotPlanTest {

	private static final Duration TEN_MINUTES = Duration.ofMinutes(10);
	private static final OptionalLong DAILY_RATE_LIMIT = OptionalLong.of(1440);

	@Test
	void aTimeWhoseSlotHasRoomKeepsItsMinute() {
		SlotPlan plan = new SlotPlan(TEN_MINUTES, DAILY_RATE_LIMIT, List.of(new SlotBooking(time("09:00"), 4)));

		assertThat(plan.placeEdited(time("09:05"), 6))
				.isEqualTo(new SlotPlacement(time("09:05"), time("09:05"), false));
	}

	@Test
	void aTimeMovesForwardToTheStartOfTheFirstSlotWhereItsCostFits() {
		SlotPlan plan = new SlotPlan(TEN_MINUTES, DAILY_RATE_LIMIT, List.of(new SlotBooking(time("09:00"), 6),
				new SlotBooking(time("09:10"), 8), new SlotBooking(time("09:20"), 2)));

		assertThat(plan.placeEdited(time("09:05"), 5))
				.isEqualTo(new SlotPlacement(time("09:05"), time("09:20"), true));
	}

	@Test
	void theLastSlotsOfTheDayMoveOnToTheFirstOnes() {
		SlotPlan plan = new SlotPlan(TEN_MINUTES, DAILY_RATE_LIMIT, List.of(new SlotBooking(time("23:50"), 10)));

		assertThat(plan.placeEdited(time("23:55"), 1))
				.isEqualTo(new SlotPlacement(time("23:55"), time("00:00"), true));
	}

	@Test
	void whenNoSlotHasRoomTheTimeGoesToTheLeastBusyOne() {
		SlotPlan plan = new SlotPlan(Duration.ofHours(12), OptionalLong.of(20),
				List.of(new SlotBooking(time("00:00"), 9), new SlotBooking(time("12:00"), 7)));

		assertThat(plan.placeEdited(time("01:00"), 5))
				.isEqualTo(new SlotPlacement(time("01:00"), time("12:00"), true));
	}

	@Test
	void eachPlacedTimeTakesRoomFromTheNextOne() {
		SlotPlan plan = new SlotPlan(TEN_MINUTES, DAILY_RATE_LIMIT, List.of());

		plan.placeEdited(time("09:00"), 7);

		assertThat(plan.placeEdited(time("09:01"), 7).assigned()).isEqualTo(time("09:10"));
	}

	@Test
	void aNewHandleGoesToTheLeastBusySlotFromItsDefaultTimeOn() {
		SlotPlan plan = new SlotPlan(TEN_MINUTES, DAILY_RATE_LIMIT, List.of(new SlotBooking(time("09:00"), 1),
				new SlotBooking(time("09:10"), 1), new SlotBooking(time("09:30"), 1)));

		assertThat(plan.placeNew(time("09:00"), 1))
				.isEqualTo(new SlotPlacement(time("09:00"), time("09:20"), false));
	}

	@Test
	void aNewHandleMovedOffAFullSlotCountsAsPushed() {
		SlotPlan plan = new SlotPlan(TEN_MINUTES, DAILY_RATE_LIMIT, List.of(new SlotBooking(time("09:00"), 10)));

		assertThat(plan.placeNew(time("09:00"), 3))
				.isEqualTo(new SlotPlacement(time("09:00"), time("09:10"), true));
	}

	@Test
	void withoutACountedRateLimitTimesStayButNewHandlesStillSpreadOut() {
		SlotPlan plan = new SlotPlan(TEN_MINUTES, OptionalLong.empty(), List.of(new SlotBooking(time("09:00"), 500)));

		assertThat(plan.placeEdited(time("09:03"), 500))
				.isEqualTo(new SlotPlacement(time("09:03"), time("09:03"), false));
		assertThat(plan.placeNew(time("09:00"), 1))
				.isEqualTo(new SlotPlacement(time("09:00"), time("09:10"), false));
	}

	@Test
	void slotsCutTheDayIntoWholeMinutesEvenly() {
		assertThatThrownBy(() -> new SlotPlan(Duration.ofMinutes(7), DAILY_RATE_LIMIT, List.of()))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SlotPlan(Duration.ofSeconds(90), DAILY_RATE_LIMIT, List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	private static LocalTime time(String text) {
		return LocalTime.parse(text);
	}
}
