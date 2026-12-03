package com.harvester.socialmediaharvester.repository;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.Handle;

import reactor.core.publisher.Mono;

/** Handles one at a time; the lists of Handles are {@link HandleListRepository}. */
public interface HandleRepository extends ReactiveCrudRepository<Handle, Long> {

	@Query("SELECT * FROM handle WHERE id = :id AND status <> 'REMOVED'")
	Mono<Handle> findNotRemoved(long id);

	Mono<Handle> findByPlatformKeyAndPlatformAccountId(String platformKey, String platformAccountId);

	@Modifying
	@Query("UPDATE handle SET status = 'REMOVED' WHERE brand_id = :brandId AND status <> 'REMOVED'")
	Mono<Long> removeAllOfBrand(long brandId);
}
