package com.harvester.socialmediaharvester.repository;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.Handle;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Handles as stored; the lists the screens show are {@link HandleListRepository}. */
public interface HandleRepository extends ReactiveCrudRepository<Handle, Long> {

	@Query("SELECT * FROM handle WHERE id = :id AND status <> 'REMOVED'")
	Mono<Handle> findNotRemoved(long id);

	@Query("SELECT * FROM handle WHERE brand_id = :brandId AND status = 'ACTIVE' ORDER BY id")
	Flux<Handle> findActiveOfBrand(long brandId);

	@Query("SELECT * FROM handle WHERE brand_id = :brandId AND platform_key = :platformKey AND status = 'ACTIVE'"
			+ " ORDER BY id")
	Flux<Handle> findActiveOfBrandOnPlatform(long brandId, String platformKey);

	@Query("SELECT * FROM handle WHERE platform_key = :platformKey AND status = 'ACTIVE' ORDER BY id")
	Flux<Handle> findActiveOnPlatform(String platformKey);

	Mono<Handle> findByPlatformKeyAndPlatformAccountId(String platformKey, String platformAccountId);

	@Query("SELECT id FROM handle WHERE brand_id = :brandId AND status <> 'REMOVED'")
	Flux<Long> findIdsNotRemovedOfBrand(long brandId);

	@Modifying
	@Query("UPDATE handle SET status = 'REMOVED' WHERE brand_id = :brandId AND status <> 'REMOVED'")
	Mono<Long> removeAllOfBrand(long brandId);
}
