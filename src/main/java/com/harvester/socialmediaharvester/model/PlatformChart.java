package com.harvester.socialmediaharvester.model;

import java.time.LocalDate;
import java.util.List;

/**
 * A Brand's chart for one Platform, its Handles stacked over the same days. There is never a chart across
 * Platforms: a view on one Platform is not a view on another.
 */
public record PlatformChart(String platformKey, List<LocalDate> days, List<HandleSeries> handles) {
}
