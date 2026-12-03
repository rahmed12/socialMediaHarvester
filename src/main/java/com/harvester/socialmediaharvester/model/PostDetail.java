package com.harvester.socialmediaharvester.model;

import java.util.List;

/** A Post as its side panel shows it: as listed, with every Metric Snapshot, the oldest first. */
public record PostDetail(PostInList listed, List<MetricSnapshot> metricSnapshots) {
}
