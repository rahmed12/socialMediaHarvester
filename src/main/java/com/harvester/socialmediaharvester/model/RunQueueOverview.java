package com.harvester.socialmediaharvester.model;

import java.util.List;

/**
 * The Collection Runs screen: runs waiting in the queue, in the order they would be claimed, and the latest runs
 * that started, running ones included.
 */
public record RunQueueOverview(List<CollectionRunInList> queued, List<CollectionRunInList> recent) {
}
