package com.harvester.socialmediaharvester.dto;

import java.time.LocalDate;
import java.util.List;

import com.harvester.socialmediaharvester.model.ChartSource;

/**
 * A Brand's chart for one Platform: each Handle's values for each of {@code days}, for the metric picker's choices.
 * No total: the frontend stacks the Handles.
 */
public record PlatformChartResponse(String platformKey, String platformName, List<LocalDate> days,
		List<HandleSeries> handles) {

	/** One Handle's values, one per day; {@code null} is not given. {@code sources} labels each value. */
	public record HandleSeries(long handleId, String name, List<Long> views, List<Long> likes, List<Long> comments,
			Sources sources) {
	}

	/** Private, Public or Mixed for each day's value of each metric; {@code null} when the value is not given. */
	public record Sources(List<ChartSource> views, List<ChartSource> likes, List<ChartSource> comments) {
	}
}
