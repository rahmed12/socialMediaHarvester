package com.harvester.socialmediaharvester.controller;

import java.util.List;
import java.util.function.Function;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.ChartDayResponse;
import com.harvester.socialmediaharvester.dto.FollowersPointResponse;
import com.harvester.socialmediaharvester.dto.HandleChartsResponse;
import com.harvester.socialmediaharvester.dto.PlatformChartResponse;
import com.harvester.socialmediaharvester.model.ChartDay;
import com.harvester.socialmediaharvester.model.ChartSource;
import com.harvester.socialmediaharvester.model.HandleCharts;
import com.harvester.socialmediaharvester.model.HandleSeries;
import com.harvester.socialmediaharvester.model.HandleSnapshot;
import com.harvester.socialmediaharvester.model.MetricSources;
import com.harvester.socialmediaharvester.model.MetricTotals;
import com.harvester.socialmediaharvester.model.PlatformChart;
import com.harvester.socialmediaharvester.service.ChartService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** A Handle's and a Brand's Charts tabs; every role reads them. */
@RestController
public class ChartController {

	private final ChartService charts;
	private final PlatformRegistry platforms;

	public ChartController(ChartService charts, PlatformRegistry platforms) {
		this.charts = charts;
		this.platforms = platforms;
	}

	@GetMapping("/api/handles/{handleId}/charts")
	Mono<HandleChartsResponse> ofHandle(@PathVariable long handleId) {
		return charts.ofHandle(handleId).map(ChartController::toResponse);
	}

	@GetMapping("/api/brands/{brandId}/charts")
	Flux<PlatformChartResponse> ofBrand(@PathVariable long brandId) {
		return charts.ofBrand(brandId).map(this::toResponse);
	}

	private static HandleChartsResponse toResponse(HandleCharts handleCharts) {
		return new HandleChartsResponse(handleCharts.metrics().stream().map(ChartController::toResponse).toList(),
				handleCharts.followers().stream().map(ChartController::toResponse).toList());
	}

	private static ChartDayResponse toResponse(ChartDay chartDay) {
		MetricTotals totals = chartDay.totals();
		MetricSources sources = chartDay.sources();
		return new ChartDayResponse(chartDay.day(), totals.views(), totals.likes(), totals.comments(),
				totals.shares(), totals.saves(), totals.reach(), totals.watchTimeSeconds(),
				new ChartDayResponse.Sources(sources.views(), sources.likes(), sources.comments(), sources.shares(),
						sources.saves(), sources.reach(), sources.watchTimeSeconds()));
	}

	private static FollowersPointResponse toResponse(HandleSnapshot snapshot) {
		return new FollowersPointResponse(snapshot.observedAt(), snapshot.followers(), snapshot.postCount());
	}

	private PlatformChartResponse toResponse(PlatformChart chart) {
		return new PlatformChartResponse(chart.platformKey(), platforms.displayName(chart.platformKey()),
				chart.days(), chart.handles().stream().map(ChartController::toResponse).toList());
	}

	private static PlatformChartResponse.HandleSeries toResponse(HandleSeries series) {
		return new PlatformChartResponse.HandleSeries(series.handleId(), series.name(),
				valuesOf(series, MetricTotals::views), valuesOf(series, MetricTotals::likes),
				valuesOf(series, MetricTotals::comments),
				new PlatformChartResponse.Sources(sourcesOf(series, MetricSources::views),
						sourcesOf(series, MetricSources::likes), sourcesOf(series, MetricSources::comments)));
	}

	/** A day without the value keeps its place as {@code null}. */
	private static List<Long> valuesOf(HandleSeries series, Function<MetricTotals, Long> metric) {
		return series.days().stream().map(day -> metric.apply(day.totals())).toList();
	}

	private static List<ChartSource> sourcesOf(HandleSeries series, Function<MetricSources, ChartSource> metric) {
		return series.days().stream().map(day -> metric.apply(day.sources())).toList();
	}
}
