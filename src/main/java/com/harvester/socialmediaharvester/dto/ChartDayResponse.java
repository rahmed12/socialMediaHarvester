package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One day (UTC) of a Handle chart, one value per metric line; {@code null} is not given, never 0. */
public record ChartDayResponse(LocalDate day, Long views, Long likes, Long comments, Long shares, Long saves,
		Long reach, BigDecimal watchTimeSeconds) {
}
