package com.harvester.socialmediaharvester.platform.youtube;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import com.harvester.socialmediaharvester.model.DayRule;
import com.harvester.socialmediaharvester.model.PlatformScheduling;

/** YouTube's scheduling settings: a default Collection Schedule, and {@code max-parallel-runs} or no limit. */
class YouTubeSchedulingSettingsTest {

	private static final String PREFIX = YouTubeSchedulingSettings.PREFIX;

	@Test
	void theDefaultScheduleAndParallelRunLimitComeFromTheSettings() {
		PlatformScheduling scheduling = bind(Map.of(PREFIX + ".default-schedule.times[0]", "17:00",
				PREFIX + ".default-schedule.times[1]", "05:30", PREFIX + ".default-schedule.day-rule", "WEEKDAYS",
				PREFIX + ".default-schedule.weekdays[0]", "MONDAY", PREFIX + ".max-parallel-runs", "4"));

		assertThat(scheduling.defaultSchedule().times()).containsExactly(LocalTime.of(5, 30), LocalTime.of(17, 0));
		assertThat(scheduling.defaultSchedule().dayRule()).isInstanceOf(DayRule.Weekdays.class);
		assertThat(scheduling.parallelRunLimit()).hasValue(4);
	}

	@Test
	void anEmptyMaxParallelRunsMeansNoLimit() {
		PlatformScheduling scheduling = bind(Map.of(PREFIX + ".default-schedule.times[0]", "09:00",
				PREFIX + ".default-schedule.day-rule", "EVERY_DAY", PREFIX + ".max-parallel-runs", ""));

		assertThat(scheduling.parallelRunLimit()).isEmpty();
	}

	@Test
	void theSlotLengthComesFromTheSettings() {
		PlatformScheduling scheduling = bind(Map.of(PREFIX + ".default-schedule.times[0]", "09:00",
				PREFIX + ".default-schedule.day-rule", "EVERY_DAY", PREFIX + ".slot-length-minutes", "15"));

		assertThat(scheduling.slotLength()).isEqualTo(Duration.ofMinutes(15));
	}

	@Test
	void theCodeHasNoSlotLengthOfItsOwn() {
		Map<String, String> noSlotLength = Map.of(PREFIX + ".default-schedule.times[0]", "09:00",
				PREFIX + ".default-schedule.day-rule", "EVERY_DAY");
		Binder binder = new Binder(List.of(new MapConfigurationPropertySource(noSlotLength)));

		assertThat(binder.bind(PREFIX, YouTubeSchedulingSettings.class).get().slotLengthMinutes()).isNull();
	}

	/** Binds the settings, with {@code platforms/youtube.yml}'s 10-minute slots unless they name a slot length. */
	private static PlatformScheduling bind(Map<String, String> settings) {
		Map<String, String> withSlotLength = new HashMap<>(settings);
		withSlotLength.putIfAbsent(PREFIX + ".slot-length-minutes", "10");
		Binder binder = new Binder(List.of(new MapConfigurationPropertySource(withSlotLength)));
		return binder.bind(PREFIX, YouTubeSchedulingSettings.class).get().toScheduling();
	}
}
