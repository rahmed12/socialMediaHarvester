package com.harvester.socialmediaharvester.model;

import java.math.BigDecimal;

/**
 * Metric Snapshot values summed over a Handle's Posts. {@code null} is a metric no Post's snapshot gave, never 0.
 * Average view duration is left out: a sum of averages means nothing.
 */
public record MetricTotals(Long views, Long likes, Long comments, Long shares, Long saves, Long reach,
		BigDecimal watchTimeSeconds) {

	/** A day with no Metric Snapshot yet. */
	public static final MetricTotals NOT_GIVEN = new MetricTotals(null, null, null, null, null, null, null);
}
