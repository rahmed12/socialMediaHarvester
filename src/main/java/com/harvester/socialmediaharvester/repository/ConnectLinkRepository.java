package com.harvester.socialmediaharvester.repository;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.ConnectLink;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ConnectLinkRepository extends ReactiveCrudRepository<ConnectLink, Long> {

	Mono<ConnectLink> findByToken(String token);

	@Query("SELECT * FROM connect_link WHERE brand_id = :brandId ORDER BY created_at DESC, id DESC")
	Flux<ConnectLink> findAllOfBrand(long brandId);
}
