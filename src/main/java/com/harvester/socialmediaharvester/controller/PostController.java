package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.MetricsResponse;
import com.harvester.socialmediaharvester.dto.PostDetailResponse;
import com.harvester.socialmediaharvester.dto.PostQuery;
import com.harvester.socialmediaharvester.dto.PostResponse;
import com.harvester.socialmediaharvester.dto.RawPayloadResponse;
import com.harvester.socialmediaharvester.model.MetricSnapshot;
import com.harvester.socialmediaharvester.model.Post;
import com.harvester.socialmediaharvester.model.PostDetail;
import com.harvester.socialmediaharvester.model.PostFilter;
import com.harvester.socialmediaharvester.model.PostInList;
import com.harvester.socialmediaharvester.model.RawPayload;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.service.PostService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A Handle's Posts tab ({@code /api/handles/{id}/posts}), the Posts screen ({@code /api/posts}) and the Post side
 * panel ({@code /api/posts/{id}}): every role reads them. The latest Raw Payload is Admin-only (SecurityConfig).
 */
@RestController
public class PostController {

	private final PostService posts;
	private final PlatformRegistry platforms;

	public PostController(PostService posts, PlatformRegistry platforms) {
		this.posts = posts;
		this.platforms = platforms;
	}

	@GetMapping("/api/handles/{handleId}/posts")
	Flux<PostResponse> listOfHandle(@PathVariable long handleId, @ModelAttribute PostQuery query) {
		return list(filterOf(query).ofHandle(handleId), query);
	}

	@GetMapping("/api/posts")
	Flux<PostResponse> listAll(@ModelAttribute PostQuery query) {
		return list(filterOf(query), query);
	}

	@GetMapping("/api/posts/{id}")
	Mono<PostDetailResponse> find(@PathVariable long id) {
		return posts.findOne(id).map(this::toResponse);
	}

	@GetMapping("/api/posts/{id}/raw-payload")
	Mono<RawPayloadResponse> latestRawPayload(@PathVariable long id) {
		return posts.latestRawPayload(id).map(PostController::toResponse);
	}

	private Flux<PostResponse> list(PostFilter filter, PostQuery query) {
		return posts.find(filter, query.pageOrFirst(), query.size()).map(this::toResponse);
	}

	private static PostFilter filterOf(PostQuery query) {
		return new PostFilter(null, query.brandId(), query.platform(), query.postType(), query.state(),
				query.publishedFrom(), query.publishedTo(), query.sort());
	}

	private PostResponse toResponse(PostInList listed) {
		Post post = listed.post();
		return new PostResponse(post.id(), post.platformPostId(), post.publishedAt(), post.permalink(), post.title(),
				post.text(), post.thumbnailUrl(), post.mediaUrl(), post.durationSeconds(), post.postType(),
				post.nativeType(), listed.state(), post.unavailableAt(), post.handleId(), listed.handleName(),
				listed.brandId(), listed.brandName(), post.platformKey(), platforms.displayName(post.platformKey()),
				toResponse(listed.latestMetrics()), listed.metricSnapshots());
	}

	private PostDetailResponse toResponse(PostDetail detail) {
		PostInList listed = detail.listed();
		Post post = listed.post();
		return new PostDetailResponse(post.id(), post.platformPostId(), post.publishedAt(), post.permalink(),
				post.title(), post.text(), post.thumbnailUrl(), post.mediaUrl(), post.durationSeconds(),
				post.postType(), post.nativeType(), listed.state(), post.unavailableAt(), post.handleId(),
				listed.handleName(), listed.brandId(), listed.brandName(), post.platformKey(),
				platforms.displayName(post.platformKey()),
				detail.metricSnapshots().stream().map(PostController::toResponse).toList());
	}

	private static MetricsResponse toResponse(MetricSnapshot snapshot) {
		if (snapshot == null) {
			return null;
		}
		return new MetricsResponse(snapshot.observedAt(), snapshot.label(), snapshot.views(), snapshot.likes(),
				snapshot.comments(), snapshot.shares(), snapshot.saves(), snapshot.reach(),
				snapshot.watchTimeSeconds(), snapshot.averageViewDurationSeconds());
	}

	private static RawPayloadResponse toResponse(RawPayload payload) {
		return new RawPayloadResponse(payload.id(), payload.label(), payload.endpoint(), payload.apiVersion(),
				payload.fetchedAt(), payload.content());
	}
}
