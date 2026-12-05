package com.harvester.socialmediaharvester.model;

/**
 * Where each metric of a chart day comes from; {@code null} when no Post gives it. A chart marks where a metric's
 * source switches.
 */
public record MetricSources(ChartSource views, ChartSource likes, ChartSource comments, ChartSource shares,
		ChartSource saves, ChartSource reach, ChartSource watchTimeSeconds) {

	/** A day with no Metric Snapshot yet. */
	public static final MetricSources NOT_GIVEN = new MetricSources(null, null, null, null, null, null, null);
}
