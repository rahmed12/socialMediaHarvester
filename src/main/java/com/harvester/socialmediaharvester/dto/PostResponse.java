package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.harvester.socialmediaharvester.model.PostType;

/**
 * A Post with its latest metrics ({@code null} before its first Metric Snapshot) and how many Metric Snapshots it
 * has.
 */
public record PostResponse(long id, String platformPostId, Instant publishedAt, String permalink, String title,
		String text, String thumbnailUrl, String mediaUrl, BigDecimal durationSeconds, PostType postType,
		String nativeType, MetricsResponse latestMetrics, long metricSnapshots) {
}
