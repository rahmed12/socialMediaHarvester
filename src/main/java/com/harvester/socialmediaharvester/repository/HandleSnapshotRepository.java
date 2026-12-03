package com.harvester.socialmediaharvester.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.HandleSnapshot;

/** Handle Snapshots are only ever added; the database refuses a second one per Handle, Collection Run and label. */
public interface HandleSnapshotRepository extends ReactiveCrudRepository<HandleSnapshot, Long> {
}
