package com.harvester.socialmediaharvester.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.MetricSnapshot;

import reactor.core.publisher.Flux;

/**
 * Metric Snapshots are only ever added, never removed; the database refuses a second one per Post, Collection Run
 * and label. A re-run of the Normalizer re-derives one in place from its own Raw Payload.
 */
public interface MetricSnapshotRepository extends ReactiveCrudRepository<MetricSnapshot, Long> {

	Flux<MetricSnapshot> findAllByRawPayloadId(long rawPayloadId);

	Flux<MetricSnapshot> findByPostIdOrderByObservedAtAscIdAsc(long postId);
}
