package com.harvester.socialmediaharvester.model;

/**
 * A Platform's YAML field mappings for the Normalizer (ADR 0003): where each fixed field sits in a Raw Payload, as a
 * JSON Pointer such as {@code /statistics/viewCount}. A field without a path is one the Platform doesn't give.
 * Fields that need code (Post Type, durations) come from the Platform's code hook instead.
 *
 * @param metrics where the metrics sit in a Post's Public payload
 * @param privateMetrics where the metrics sit in a Post's Private payload, or {@code null} when the Platform has no
 *        Private Data
 */
public record NormalizerMapping(PostFields post, MetricFields metrics, HandleFields handle,
		MetricFields privateMetrics) {

	public record PostFields(String publishedAt, String title, String text, String thumbnailUrl, String mediaUrl) {
	}

	public record MetricFields(String views, String likes, String comments, String shares, String saves, String reach,
			String watchTimeSeconds, String averageViewDurationSeconds) {
	}

	/** {@code followers} is subscribers on YouTube. */
	public record HandleFields(String followers, String postCount) {
	}
}
