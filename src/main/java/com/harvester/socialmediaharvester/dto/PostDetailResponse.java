package com.harvester.socialmediaharvester.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.harvester.socialmediaharvester.model.PostState;
import com.harvester.socialmediaharvester.model.PostType;

/**
 * A Post as its side panel shows it: every Metric Snapshot, the oldest first. Its Raw Payload is not here: only
 * Admins read it, from {@code /api/posts/{id}/raw-payload}.
 */
public record PostDetailResponse(long id, String platformPostId, Instant publishedAt, String permalink, String title,
		String text, String thumbnailUrl, String mediaUrl, BigDecimal durationSeconds, PostType postType,
		String nativeType, PostState state, Instant unavailableSince, long handleId, String handleName, long brandId,
		String brandName, String platform, String platformName, List<MetricsResponse> metricSnapshots) {
}
