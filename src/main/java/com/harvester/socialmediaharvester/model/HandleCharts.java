package com.harvester.socialmediaharvester.model;

import java.util.List;

/**
 * A Handle's Charts tab: its metric totals day by day, from its first Metric Snapshot to today, and its Handle
 * Snapshots in time order for the follower chart.
 */
public record HandleCharts(List<ChartDay> metrics, List<HandleSnapshot> followers) {
}
