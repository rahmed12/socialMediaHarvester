package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.Post;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Posts one at a time; the Posts tab's list is {@link PostListRepository}. */
public interface PostRepository extends ReactiveCrudRepository<Post, Long> {

	Mono<Post> findByPlatformKeyAndPlatformPostId(String platformKey, String platformPostId);

	/**
	 * The Platform post ids of the Handle's Tracked Posts: published since {@code windowStart}, not Unavailable. A
	 * Post without a publish time counts from when it was first seen, as in {@link PostListRepository}.
	 */
	@Query("""
			SELECT platform_post_id FROM post
			WHERE handle_id = :handleId AND unavailable_at IS NULL
			  AND COALESCE(published_at, first_seen_at) >= :windowStart
			ORDER BY COALESCE(published_at, first_seen_at) DESC, id
			""")
	Flux<String> findTrackedPostIds(long handleId, Instant windowStart);

	/**
	 * The Platform post ids of the Handle's Frozen Posts (published before {@code windowStart}, not Unavailable)
	 * last fetched before {@code lastFetchedBefore}: those a Retention Refresh re-fetches.
	 */
	@Query("""
			SELECT platform_post_id FROM post
			WHERE handle_id = :handleId AND unavailable_at IS NULL AND published_at < :windowStart
			  AND last_seen_at < :lastFetchedBefore
			ORDER BY published_at DESC, id
			""")
	Flux<String> findRetentionRefreshDue(long handleId, Instant windowStart, Instant lastFetchedBefore);

	/** Makes the Post an Unavailable Post as of {@code at}, unless it already is one. */
	@Modifying
	@Query("""
			UPDATE post SET unavailable_at = :at
			WHERE handle_id = :handleId AND platform_post_id = :platformPostId AND unavailable_at IS NULL
			""")
	Mono<Long> markUnavailable(long handleId, String platformPostId, Instant at);

	/** The Post whose latest Raw Payload this is, if any. */
	Mono<Post> findByLatestRawPayloadId(long rawPayloadId);
}
