package com.harvester.socialmediaharvester.model;

import java.math.BigDecimal;
import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * A single piece of content a Handle published, in the shape common to all Platforms (GLOSSARY.md). It always
 * reflects its latest Raw Payload and is updated in place; its metrics live in its Metric Snapshots.
 */
@Table("post")
public record Post(@Id Long id, long handleId, String platformKey, String platformPostId, Instant publishedAt,
		String permalink, String title, String text, String thumbnailUrl, String mediaUrl, BigDecimal durationSeconds,
		PostType postType, String nativeType, Instant firstSeenAt, Instant lastSeenAt, Instant unavailableAt,
		long latestRawPayloadId) {

	public static Post firstSeen(RawPayload payload, PostContent content) {
		return new Post(null, payload.handleId(), payload.platformKey(), payload.platformPostId(),
				content.publishedAt(), content.permalink(), content.title(), content.text(), content.thumbnailUrl(),
				content.mediaUrl(), content.durationSeconds(), content.postType(), content.nativeType(), payload.fetchedAt(),
				payload.fetchedAt(), null, payload.id());
	}

	/** The same Post as a newer Raw Payload shows it. */
	public Post refreshedFrom(RawPayload payload, PostContent content) {
		return new Post(id, handleId, platformKey, platformPostId, content.publishedAt(), content.permalink(),
				content.title(), content.text(), content.thumbnailUrl(), content.mediaUrl(), content.durationSeconds(),
				content.postType(), content.nativeType(), firstSeenAt, payload.fetchedAt(), unavailableAt,
				payload.id());
	}

	/** An Unavailable Post: the Platform said it is gone. It gets no new Metric Snapshots. */
	public boolean isUnavailable() {
		return unavailableAt != null;
	}

	/** The same Post re-derived from its latest Raw Payload, which stays its latest. */
	public Post rederived(PostContent content) {
		return new Post(id, handleId, platformKey, platformPostId, content.publishedAt(), content.permalink(),
				content.title(), content.text(), content.thumbnailUrl(), content.mediaUrl(), content.durationSeconds(),
				content.postType(), content.nativeType(), firstSeenAt, lastSeenAt, unavailableAt, latestRawPayloadId);
	}
}
