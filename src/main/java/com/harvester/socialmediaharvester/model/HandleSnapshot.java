package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * A Handle's account-wide counts from one Collection Run (GLOSSARY.md), append-only; {@code null} is not given.
 * {@code followers} is subscribers on YouTube; {@code rawPayloadId} goes {@code null} once purged (ADR 0006).
 */
@Table("handle_snapshot")
public record HandleSnapshot(@Id Long id, long handleId, long collectionRunId, DataLabel label, Long rawPayloadId,
		Instant observedAt, Long followers, Long postCount) {
}
