package com.harvester.socialmediaharvester.model;

import java.time.LocalDate;

/**
 * One Handle's totals on one day (UTC) from the snapshots of one label only: each Post's latest Metric Snapshot of
 * that label as of the end of the day, summed. Public and Private totals are never added together.
 */
public record LabelledDailyTotals(long handleId, LocalDate day, DataLabel label, MetricTotals totals) {
}
