package com.harvester.socialmediaharvester.model;

import java.time.LocalDate;

/** One day (UTC) of a chart: the totals charted for it, and the label each of them comes from. */
public record ChartDay(LocalDate day, MetricTotals totals, MetricSources sources) {
}
