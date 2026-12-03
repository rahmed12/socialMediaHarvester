package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** A Handle's Charts tab: its metric totals day by day, and its follower or subscriber counts. */
public record HandleChartsResponse(List<ChartDayResponse> metrics, List<FollowersPointResponse> followers) {
}
