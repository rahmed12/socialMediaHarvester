package com.harvester.socialmediaharvester.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.HandleSnapshot;

import reactor.core.publisher.Flux;

/**
 * Handle Snapshots are only ever added, never removed; the database refuses a second one per Handle, Collection Run
 * and label. A re-run of the Normalizer re-derives one in place from its own Raw Payload.
 */
public interface HandleSnapshotRepository extends ReactiveCrudRepository<HandleSnapshot, Long> {

	Flux<HandleSnapshot> findAllByRawPayloadId(long rawPayloadId);

	/** The Handle's snapshots of this label, oldest first. */
	Flux<HandleSnapshot> findByHandleIdAndLabelOrderByObservedAtAscIdAsc(long handleId, DataLabel label);
}
