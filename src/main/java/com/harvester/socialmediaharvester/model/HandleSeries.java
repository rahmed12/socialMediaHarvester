package com.harvester.socialmediaharvester.model;

import java.util.List;

/** One Handle's line on a Brand chart: its totals for each of the chart's days. */
public record HandleSeries(long handleId, String name, List<ChartDay> days) {
}
