package com.harvester.socialmediaharvester.model;

/**
 * A Post as the Handle's Posts tab lists it: with its latest Metric Snapshot ({@code null} if it has none) and how
 * many it has.
 */
public record PostInList(Post post, MetricSnapshot latestMetrics, long metricSnapshots) {
}
