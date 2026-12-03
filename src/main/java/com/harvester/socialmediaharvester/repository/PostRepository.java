package com.harvester.socialmediaharvester.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.Post;

import reactor.core.publisher.Mono;

/** Posts one at a time; the Posts tab's list is {@link PostListRepository}. */
public interface PostRepository extends ReactiveCrudRepository<Post, Long> {

	Mono<Post> findByPlatformKeyAndPlatformPostId(String platformKey, String platformPostId);

	/** The Post whose latest Raw Payload this is, if any. */
	Mono<Post> findByLatestRawPayloadId(long rawPayloadId);
}
