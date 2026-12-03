package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.util.Collection;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.Authorization;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Authorizations one at a time; a Handle's list of them is {@link AuthorizationListRepository}. */
public interface AuthorizationRepository extends ReactiveCrudRepository<Authorization, Long> {

	@Query("SELECT * FROM handle_authorization WHERE handle_id = :handleId AND state = 'ACTIVE'")
	Mono<Authorization> findActive(long handleId);

	/** The Handle's Authorizations that have not ended for good: Active or Expired. */
	@Query("SELECT * FROM handle_authorization WHERE handle_id = :handleId AND state IN ('ACTIVE', 'EXPIRED')")
	Flux<Authorization> findLive(long handleId);

	/** The Active or Expired Authorizations this Platform user granted on any of these Platforms' Handles. */
	@Query("""
			SELECT a.* FROM handle_authorization a JOIN handle h ON h.id = a.handle_id
			WHERE a.granted_by_user_id = :platformUserId AND h.platform_key IN (:platformKeys)
			  AND a.state IN ('ACTIVE', 'EXPIRED')
			ORDER BY a.id
			""")
	Flux<Authorization> findLiveGrantedBy(String platformUserId, Collection<String> platformKeys);

	/** Authorizations of the Platform's Handles that became Expired at or before this time. */
	@Query("""
			SELECT a.* FROM handle_authorization a JOIN handle h ON h.id = a.handle_id
			WHERE a.state = 'EXPIRED' AND h.platform_key = :platformKey AND a.ended_at <= :endedBy
			ORDER BY a.ended_at, a.id
			""")
	Flux<Authorization> findExpiredOfPlatform(String platformKey, Instant endedBy);
}
