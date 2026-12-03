package com.harvester.socialmediaharvester.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.MetricSnapshot;

/** Metric Snapshots are only ever added; the database refuses a second one per Post, Collection Run and label. */
public interface MetricSnapshotRepository extends ReactiveCrudRepository<MetricSnapshot, Long> {
}
