package com.harvester.socialmediaharvester.model;

import java.math.BigDecimal;
import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * The engagement counts of a Post from one fetch, Public or Private, never both (GLOSSARY.md). Append-only; a
 * {@code null} count is one the Platform didn't give, never 0. One per Post, Collection Run and label.
 *
 * @param rawPayloadId {@code null} once the purge deleted the Raw Payload (ADR 0006)
 * @param authorizationId the Authorization that fetched it; {@code null} for the System Credential, not Private
 */
@Table("metric_snapshot")
public record MetricSnapshot(@Id Long id, long postId, long collectionRunId, DataLabel label, Long rawPayloadId,
		Instant observedAt, Long views, Long likes, Long comments, Long shares, Long saves, Long reach,
		BigDecimal watchTimeSeconds, BigDecimal averageViewDurationSeconds, Long authorizationId) {
}
