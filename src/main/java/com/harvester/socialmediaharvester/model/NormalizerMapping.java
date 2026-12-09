package com.harvester.socialmediaharvester.model;

/**
 * A Platform's YAML field mappings for the Normalizer (ADR 0003): each fixed field's JSON Pointer in a Raw Payload,
 * none when not given. Fields that need code (Post Type, durations) come from the Platform's code hook.
 *
 * @param metrics where the metrics sit in a Post's Public payload
 * @param privateMetrics the same for its Private payload, {@code null} when the Platform has no Private Data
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
