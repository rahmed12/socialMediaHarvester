package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.model.HandleCharts;
import com.harvester.socialmediaharvester.model.HandleInBrand;
import com.harvester.socialmediaharvester.model.HandleSeries;
import com.harvester.socialmediaharvester.model.LabelledDailyTotals;
import com.harvester.socialmediaharvester.model.PlatformChart;
import com.harvester.socialmediaharvester.repository.ChartRepository;
import com.harvester.socialmediaharvester.repository.HandleSnapshotRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Handle and Brand charts (#23): per day (UTC), each Post's latest Metric Snapshot as of that day, summed over a
 * Handle's Posts, from the first snapshot to today. Only totals of what was observed: no total across Platforms, no
 * growth figures or other derived metrics.
 */
@Service
public class ChartService {

	private final HandleService handles;
	private final ChartRepository charts;
	private final HandleSnapshotRepository handleSnapshots;
	private final Clock clock;
	private final ChartSourceSelection sourceSelection = new ChartSourceSelection();

	public ChartService(HandleService handles, ChartRepository charts, HandleSnapshotRepository handleSnapshots,
			Clock clock) {
		this.handles = handles;
		this.charts = charts;
		this.handleSnapshots = handleSnapshots;
		this.clock = clock;
	}

	/** The Handle's Charts tab. Fails with {@code HandleNotFoundException}. */
	public Mono<HandleCharts> ofHandle(long handleId) {
		return handles.findOne(handleId)
				.flatMap(handle -> seriesOf(List.of(handle)))
				.flatMap(chart -> handleSnapshots
						.findByHandleIdAndLabelOrderByObservedAtAscIdAsc(handleId, sourceSelection.followerSource())
						.collectList()
						.map(followers -> new HandleCharts(onlySeries(chart).days(), followers)));
	}

	/**
	 * The Brand's Charts tab: one chart per Platform its Handles are on, by Platform key, each Handle a line over
	 * the same days. Fails with {@code BrandNotFoundException}.
	 */
	public Flux<PlatformChart> ofBrand(long brandId) {
		return handles.findAllOfBrand(brandId)
				.collect(Collectors.groupingBy(HandleInBrand::platformKey, LinkedHashMap::new, Collectors.toList()))
				.flatMapMany(byPlatform -> Flux.fromIterable(byPlatform.values()))
				.concatMap(this::seriesOf);
	}

	private Mono<PlatformChart> seriesOf(List<HandleInBrand> handlesOfOnePlatform) {
		List<Long> handleIds = handlesOfOnePlatform.stream().map(HandleInBrand::id).toList();
		String platformKey = handlesOfOnePlatform.getFirst().platformKey();
		return charts.firstObservedDay(handleIds)
				.map(this::daysFrom)
				.flatMap(days -> charts.dailyTotals(handleIds, days.getFirst(), days.getLast())
						.collect(Collectors.groupingBy(LabelledDailyTotals::handleId))
						.map(totalsByHandle -> chart(platformKey, handlesOfOnePlatform, days, totalsByHandle)))
				.defaultIfEmpty(chart(platformKey, handlesOfOnePlatform, List.of(), Map.of()));
	}

	private PlatformChart chart(String platformKey, List<HandleInBrand> handlesOfOnePlatform, List<LocalDate> days,
			Map<Long, List<LabelledDailyTotals>> totalsByHandle) {
		List<HandleSeries> series = handlesOfOnePlatform.stream()
				.map(handle -> new HandleSeries(handle.id(), handle.name(),
						sourceSelection.chartDays(days, totalsByHandle.getOrDefault(handle.id(), List.of()))))
				.toList();
		return new PlatformChart(platformKey, days, series);
	}

	/** Every day from the first one to today, or just the first one if the clock is behind it. */
	private List<LocalDate> daysFrom(LocalDate firstDay) {
		LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
		List<LocalDate> days = new ArrayList<>();
		for (LocalDate day = firstDay; !day.isAfter(today) || days.isEmpty(); day = day.plusDays(1)) {
			days.add(day);
		}
		return days;
	}

	private static HandleSeries onlySeries(PlatformChart chart) {
		return chart.handles().getFirst();
	}
}
