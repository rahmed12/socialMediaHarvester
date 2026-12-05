package com.harvester.socialmediaharvester.model;

import java.math.BigDecimal;

/**
 * The Metric Snapshot values a Platform's code hook derives from a Raw Payload, where a YAML path isn't enough.
 *
 * @param likes {@code null} when the hook gives none, so the YAML path decides
 * @param watchTimeSeconds {@code null} when the hook gives none, so the YAML path decides
 */
public record DerivedMetricFields(Long likes, BigDecimal watchTimeSeconds) {

	/** The hook gives nothing: every metric comes from its YAML path. */
	public static final DerivedMetricFields NONE = new DerivedMetricFields(null, null);
}
