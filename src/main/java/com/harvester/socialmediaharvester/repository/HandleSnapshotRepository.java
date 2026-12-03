package com.harvester.socialmediaharvester.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.HandleSnapshot;

import reactor.core.publisher.Flux;

/** Handle Snapshots are only ever added; the database refuses a second one per Handle, Collection Run and label. */
public interface HandleSnapshotRepository extends ReactiveCrudRepository<HandleSnapshot, Long> {

	/** The Handle's snapshots of this label, oldest first. */
	Flux<HandleSnapshot> findByHandleIdAndLabelOrderByObservedAtAscIdAsc(long handleId, DataLabel label);
}
