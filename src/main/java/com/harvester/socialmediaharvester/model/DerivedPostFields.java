package com.harvester.socialmediaharvester.model;

import java.math.BigDecimal;

/**
 * The Post fields a Platform's code hook derives from a Raw Payload, where a YAML path isn't enough.
 *
 * @param nativeType the Platform's own type label, kept next to the Post Type
 * @param durationSeconds {@code null} when not given or not readable
 * @param text the Post's text when the YAML {@code text} path doesn't fit this payload, else {@code null}
 * @param thumbnailUrl the thumbnail when the YAML {@code thumbnail-url} path doesn't fit this payload, else
 *        {@code null}
 */
public record DerivedPostFields(PostType postType, String nativeType, String permalink, BigDecimal durationSeconds,
		String text, String thumbnailUrl) {

	/** Text and thumbnail come from their YAML paths. */
	public DerivedPostFields(PostType postType, String nativeType, String permalink, BigDecimal durationSeconds) {
		this(postType, nativeType, permalink, durationSeconds, null, null);
	}
}
