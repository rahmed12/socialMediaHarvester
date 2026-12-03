package com.harvester.socialmediaharvester.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * A Brand's chart for one Platform: each Handle's values for each of {@code days}, for the metric picker's choices.
 * No total: the frontend stacks the Handles.
 */
public record PlatformChartResponse(String platformKey, String platformName, List<LocalDate> days,
		List<HandleSeries> handles) {

	/** One Handle's values, one per day; {@code null} is not given. */
	public record HandleSeries(long handleId, String name, List<Long> views, List<Long> likes, List<Long> comments) {
	}
}
