package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.harvester.socialmediaharvester.model.ChartSource;

/**
 * One day (UTC) of a Handle chart, one value per metric line; {@code null} is not given, never 0. {@code sources}
 * says which label each value comes from, so the chart can mark where it switches.
 */
public record ChartDayResponse(LocalDate day, Long views, Long likes, Long comments, Long shares, Long saves,
		Long reach, BigDecimal watchTimeSeconds, Sources sources) {

	/** Private, Public or Mixed per metric; {@code null} when the metric is not given. */
	public record Sources(ChartSource views, ChartSource likes, ChartSource comments, ChartSource shares, ChartSource saves,
			ChartSource reach, ChartSource watchTimeSeconds) {
	}
}
