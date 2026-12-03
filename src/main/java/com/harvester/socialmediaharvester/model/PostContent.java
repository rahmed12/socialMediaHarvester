package com.harvester.socialmediaharvester.model;

import java.math.BigDecimal;
import java.time.Instant;

/** The fixed fields of a Post the Normalizer derives from one Raw Payload; {@code null} means not given. */
public record PostContent(Instant publishedAt, String permalink, String title, String text, String thumbnailUrl,
		String mediaUrl, BigDecimal durationSeconds, PostType postType, String nativeType) {
}
