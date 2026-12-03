package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.harvester.socialmediaharvester.model.PostType;

/**
 * A Post with its latest metrics ({@code null} before its first Metric Snapshot), how many Metric Snapshots it has,
 * and when it became an Unavailable Post ({@code null} while it is not one).
 */
public record PostResponse(long id, String platformPostId, Instant publishedAt, String permalink, String title,
		String text, String thumbnailUrl, String mediaUrl, BigDecimal durationSeconds, PostType postType,
		String nativeType, Instant unavailableAt, MetricsResponse latestMetrics, long metricSnapshots) {
}
