package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.harvester.socialmediaharvester.model.PostState;
import com.harvester.socialmediaharvester.model.PostType;

/**
 * A Post in a list; {@code unavailableAt} and {@code latestMetrics} are {@code null} until it is an Unavailable
 * Post or has a Metric Snapshot. {@code nativeType} is the Platform's own type label.
 */
public record PostResponse(long id, String platformPostId, Instant publishedAt, String permalink, String title,
		String text, String thumbnailUrl, String mediaUrl, BigDecimal durationSeconds, PostType postType,
		String nativeType, PostState state, Instant unavailableAt, long handleId, String handleName, long brandId,
		String brandName, String platform, String platformName, MetricsResponse latestMetrics, long metricSnapshots) {
}
