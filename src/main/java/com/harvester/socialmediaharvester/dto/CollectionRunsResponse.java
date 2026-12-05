package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** The Collection Runs screen: the queue in claim order, then the latest runs that started. */
public record CollectionRunsResponse(List<CollectionRunInListResponse> queued,
		List<CollectionRunInListResponse> recent) {
}
