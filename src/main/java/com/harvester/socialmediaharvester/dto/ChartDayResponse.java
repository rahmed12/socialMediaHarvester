package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.harvester.socialmediaharvester.model.DataLabel;

/**
 * One day (UTC) of a Handle chart, one value per metric line; {@code null} is not given, never 0. {@code sources}
 * says which label each value comes from, so the chart can mark where it switches.
 */
public record ChartDayResponse(LocalDate day, Long views, Long likes, Long comments, Long shares, Long saves,
		Long reach, BigDecimal watchTimeSeconds, Sources sources) {

	/** Private or Public per metric; {@code null} when the metric is not given. */
	public record Sources(DataLabel views, DataLabel likes, DataLabel comments, DataLabel shares, DataLabel saves,
			DataLabel reach, DataLabel watchTimeSeconds) {
	}
}
