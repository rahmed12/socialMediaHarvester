package com.harvester.socialmediaharvester.repository;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.Brand;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface BrandRepository extends ReactiveCrudRepository<Brand, Long> {

	@Query("SELECT * FROM brand WHERE removed_at IS NULL ORDER BY lower(name), id")
	Flux<Brand> findAllNotRemoved();

	@Query("SELECT * FROM brand WHERE id = :id AND removed_at IS NULL")
	Mono<Brand> findNotRemoved(long id);
}
