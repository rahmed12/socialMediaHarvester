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

	/** Whether the Handle has an Authorization granted after this one. */
	@Query("SELECT EXISTS (SELECT 1 FROM handle_authorization WHERE handle_id = :handleId AND id > :id)")
	Mono<Boolean> hasNewer(long handleId, long id);

	/**
	 * The Handle's Authorizations still holding a token: Active, Expired, or Revoked by a Meta Disconnect that kept
	 * it.
	 */
	@Query("""
			SELECT * FROM handle_authorization
			WHERE handle_id = :handleId AND (state IN ('ACTIVE', 'EXPIRED') OR access_token IS NOT NULL)
			ORDER BY id
			""")
	Flux<Authorization> findHoldingTokens(long handleId);

	/**
	 * The Authorizations this Platform user granted on any of these Platforms' Handles that still hold a token:
	 * Active, Expired, or Revoked by a Meta Disconnect that kept it.
	 */
	@Query("""
			SELECT a.* FROM handle_authorization a JOIN handle h ON h.id = a.handle_id
			WHERE a.granted_by_user_id = :platformUserId AND h.platform_key IN (:platformKeys)
			  AND (a.state IN ('ACTIVE', 'EXPIRED') OR a.access_token IS NOT NULL)
			ORDER BY a.id
			""")
	Flux<Authorization> findHoldingTokensGrantedBy(String platformUserId, Collection<String> platformKeys);

	/** Authorizations of the Platform's Handles that became Expired at or before this time. */
	@Query("""
			SELECT a.* FROM handle_authorization a JOIN handle h ON h.id = a.handle_id
			WHERE a.state = 'EXPIRED' AND h.platform_key = :platformKey AND a.ended_at <= :endedBy
			ORDER BY a.ended_at, a.id
			""")
	Flux<Authorization> findExpiredOfPlatform(String platformKey, Instant endedBy);
}
