package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * A Post's or the Handle's part of one fetch, its content the Platform's JSON unchanged; it becomes a Raw Payload.
 *
 * @param platformPostId the Platform's id of the Post, or {@code null} for the Handle's own account payload
 * @param endpoint the API call it came from, such as {@code videos.list}
 */
public record HarvestedPayload(String platformPostId, DataLabel label, String endpoint, String apiVersion,
		Instant fetchedAt, String content) {
}
