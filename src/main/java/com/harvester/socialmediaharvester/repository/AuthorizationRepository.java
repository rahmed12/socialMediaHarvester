package com.harvester.socialmediaharvester.repository;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.Authorization;

import reactor.core.publisher.Mono;

/** Authorizations one at a time; a Handle's list of them is {@link AuthorizationListRepository}. */
public interface AuthorizationRepository extends ReactiveCrudRepository<Authorization, Long> {

	@Query("SELECT * FROM handle_authorization WHERE handle_id = :handleId AND state = 'ACTIVE'")
	Mono<Authorization> findActive(long handleId);
}
