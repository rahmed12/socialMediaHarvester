package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.harvester.socialmediaharvester.model.DataLabel;

/** One Metric Snapshot's values; {@code null} is a value the Platform didn't give, shown as "—", never 0. */
public record MetricsResponse(Instant observedAt, DataLabel label, Long views, Long likes, Long comments, Long shares,
		Long saves, Long reach, BigDecimal watchTimeSeconds, BigDecimal averageViewDurationSeconds) {
}
