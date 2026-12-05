package com.harvester.socialmediaharvester.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.harvester.socialmediaharvester.model.ChartDay;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.HandleChartDay;
import com.harvester.socialmediaharvester.model.MetricSources;
import com.harvester.socialmediaharvester.model.MetricTotals;

/**
 * Lays a Handle's chart days over the chart's days. The chart query has already chosen, per Post, metric and day,
 * the Private value when given, otherwise the Public one, never both summed.
 */
class ChartSourceSelection {

	/** One Handle's chart days, one per day of {@code days}; a day the query has no row for is not given. */
	List<ChartDay> chartDays(List<LocalDate> days, List<HandleChartDay> chartDaysOfOneHandle) {
		Map<LocalDate, ChartDay> byDay = chartDaysOfOneHandle.stream()
				.map(HandleChartDay::chartDay)
				.collect(Collectors.toMap(ChartDay::day, Function.identity()));
		return days.stream()
				.map(day -> byDay.getOrDefault(day,
						new ChartDay(day, MetricTotals.NOT_GIVEN, MetricSources.NOT_GIVEN)))
				.toList();
	}

	/** The label whose Handle Snapshots the follower chart plots: YouTube's Private Data has no follower count. */
	DataLabel followerSource() {
		return DataLabel.PUBLIC;
	}
}
