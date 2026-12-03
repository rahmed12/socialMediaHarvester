package com.harvester.socialmediaharvester.model;

import java.math.BigDecimal;

/**
 * The Post fields a Platform's code hook derives from a Raw Payload, where a YAML path isn't enough.
 *
 * @param nativeType the Platform's own type label, kept next to the Post Type
 * @param durationSeconds {@code null} when not given or not readable
 */
public record DerivedPostFields(PostType postType, String nativeType, String permalink, BigDecimal durationSeconds) {
}
