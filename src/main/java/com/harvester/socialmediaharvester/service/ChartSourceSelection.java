package com.harvester.socialmediaharvester.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.harvester.socialmediaharvester.model.ChartDay;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.LabelledDailyTotals;
import com.harvester.socialmediaharvester.model.MetricTotals;

/**
 * Chooses which label's totals a chart shows on each day. Charts show Public Data only for now; #45 makes this
 * pick, per metric and per day, the Private value when it is given and the Public one otherwise, never both summed.
 */
class ChartSourceSelection {

	/** One Handle's chart days, from its per-label totals; a day without totals is not given. */
	List<ChartDay> chartDays(List<LocalDate> days, List<LabelledDailyTotals> totalsOfOneHandle) {
		Map<LocalDate, MetricTotals> publicTotals = totalsOfOneHandle.stream()
				.filter(totals -> totals.label() == DataLabel.PUBLIC)
				.collect(Collectors.toMap(LabelledDailyTotals::day, LabelledDailyTotals::totals));
		return days.stream()
				.map(day -> new ChartDay(day, publicTotals.getOrDefault(day, MetricTotals.NOT_GIVEN)))
				.toList();
	}

	/** The label whose Handle Snapshots the follower chart plots. */
	DataLabel followerSource() {
		return DataLabel.PUBLIC;
	}
}
