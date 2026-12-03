package com.harvester.socialmediaharvester.model;

/**
 * Which label each metric of a chart day comes from: Private Data when it gives the metric, otherwise Public Data;
 * {@code null} when neither does. A chart marks where a metric's source switches.
 */
public record MetricSources(DataLabel views, DataLabel likes, DataLabel comments, DataLabel shares,
		DataLabel saves, DataLabel reach, DataLabel watchTimeSeconds) {

	/** A day with no Metric Snapshot yet. */
	public static final MetricSources NOT_GIVEN = new MetricSources(null, null, null, null, null, null, null);
}
