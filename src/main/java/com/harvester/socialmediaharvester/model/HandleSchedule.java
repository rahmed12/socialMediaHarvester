package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * A Handle's stored Collection Schedule with the Handle's Platform.
 *
 * @param nextRunAt when the Handle's next regular run falls due
 */
public record HandleSchedule(long handleId, String platformKey, CollectionSchedule schedule, Instant nextRunAt) {
}
