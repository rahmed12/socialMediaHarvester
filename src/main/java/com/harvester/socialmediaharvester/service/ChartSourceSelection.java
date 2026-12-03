package com.harvester.socialmediaharvester.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.harvester.socialmediaharvester.model.ChartDay;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.LabelledDailyTotals;
import com.harvester.socialmediaharvester.model.MetricSources;
import com.harvester.socialmediaharvester.model.MetricTotals;

/**
 * Chooses which label's totals a chart shows: per metric and per day, the Private total when Private Data gives
 * that metric, otherwise the Public one, never both summed. The choice is made on a Handle's totals, so a day's
 * metric is all Private or all Public; if Private Data ever covers only some of a Handle's Posts, choosing Post by
 * Post needs the chart query changed instead.
 */
class ChartSourceSelection {

	/** One Handle's chart days, from its per-label totals; a day without totals is not given. */
	List<ChartDay> chartDays(List<LocalDate> days, List<LabelledDailyTotals> totalsOfOneHandle) {
		Map<LocalDate, MetricTotals> publicTotals = totalsLabelled(DataLabel.PUBLIC, totalsOfOneHandle);
		Map<LocalDate, MetricTotals> privateTotals = totalsLabelled(DataLabel.PRIVATE, totalsOfOneHandle);
		return days.stream()
				.map(day -> chartDay(day, publicTotals.getOrDefault(day, MetricTotals.NOT_GIVEN),
						privateTotals.getOrDefault(day, MetricTotals.NOT_GIVEN)))
				.toList();
	}

	/** The label whose Handle Snapshots the follower chart plots: YouTube's Private Data has no follower count. */
	DataLabel followerSource() {
		return DataLabel.PUBLIC;
	}

	private static Map<LocalDate, MetricTotals> totalsLabelled(DataLabel label, List<LabelledDailyTotals> totals) {
		return totals.stream()
				.filter(dayTotals -> dayTotals.label() == label)
				.collect(Collectors.toMap(LabelledDailyTotals::day, LabelledDailyTotals::totals));
	}

	private static ChartDay chartDay(LocalDate day, MetricTotals publicTotals, MetricTotals privateTotals) {
		Choice choice = new Choice(publicTotals, privateTotals);
		MetricTotals chosen = new MetricTotals(choice.value(MetricTotals::views), choice.value(MetricTotals::likes),
				choice.value(MetricTotals::comments), choice.value(MetricTotals::shares),
				choice.value(MetricTotals::saves), choice.value(MetricTotals::reach),
				choice.value(MetricTotals::watchTimeSeconds));
		MetricSources sources = new MetricSources(choice.source(MetricTotals::views),
				choice.source(MetricTotals::likes), choice.source(MetricTotals::comments),
				choice.source(MetricTotals::shares), choice.source(MetricTotals::saves),
				choice.source(MetricTotals::reach), choice.source(MetricTotals::watchTimeSeconds));
		return new ChartDay(day, chosen, sources);
	}

	/** One day's Public and Private totals of a Handle, chosen between metric by metric. */
	private record Choice(MetricTotals publicTotals, MetricTotals privateTotals) {

		<T> T value(Function<MetricTotals, T> metric) {
			T privateValue = metric.apply(privateTotals);
			return privateValue != null ? privateValue : metric.apply(publicTotals);
		}

		DataLabel source(Function<MetricTotals, ?> metric) {
			if (metric.apply(privateTotals) != null) {
				return DataLabel.PRIVATE;
			}
			return metric.apply(publicTotals) != null ? DataLabel.PUBLIC : null;
		}
	}
}
