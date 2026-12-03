package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * The account-wide counts of a Handle from one Collection Run (GLOSSARY.md). Append-only; one per Handle,
 * Collection Run and label. {@code followers} is subscribers on YouTube; {@code null} is not given.
 */
@Table("handle_snapshot")
public record HandleSnapshot(@Id Long id, long handleId, long collectionRunId, DataLabel label, long rawPayloadId,
		Instant observedAt, Long followers, Long postCount) {
}
