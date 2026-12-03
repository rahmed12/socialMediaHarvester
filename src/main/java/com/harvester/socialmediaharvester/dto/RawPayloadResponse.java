package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.harvester.socialmediaharvester.model.DataLabel;

/** A Raw Payload for Admins: its {@code content} is the Platform's JSON, unchanged, written as JSON. */
public record RawPayloadResponse(long id, DataLabel label, String endpoint, String apiVersion, Instant fetchedAt,
		@JsonRawValue String content) {
}
