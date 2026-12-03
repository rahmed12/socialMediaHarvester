package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.harvester.socialmediaharvester.model.PostState;
import com.harvester.socialmediaharvester.model.PostType;

/**
 * A Post in a list, with its Handle, Brand and Platform, its state, when it became an Unavailable Post ({@code null}
 * while it is not one), its latest metrics ({@code null} before its first Metric Snapshot) and how many Metric
 * Snapshots it has. {@code nativeType} is the Platform's own type label.
 */
public record PostResponse(long id, String platformPostId, Instant publishedAt, String permalink, String title,
		String text, String thumbnailUrl, String mediaUrl, BigDecimal durationSeconds, PostType postType,
		String nativeType, PostState state, Instant unavailableAt, long handleId, String handleName, long brandId,
		String brandName, String platform, String platformName, MetricsResponse latestMetrics, long metricSnapshots) {
}
