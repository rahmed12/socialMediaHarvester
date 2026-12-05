package com.harvester.socialmediaharvester.model;

/**
 * A Post as a list of Posts shows it: with its Handle and Brand, its state, its latest Metric Snapshot ({@code null}
 * if it has none) and how many it has.
 */
public record PostInList(Post post, String handleName, long brandId, String brandName, PostState state,
		MetricSnapshot latestMetrics, long metricSnapshots) {
}
