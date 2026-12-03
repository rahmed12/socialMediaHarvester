package com.harvester.socialmediaharvester.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.CollectionRun;

/** Collection Runs one at a time; the Runs tab's list is {@link CollectionRunListRepository}. */
public interface CollectionRunRepository extends ReactiveCrudRepository<CollectionRun, Long> {
}
