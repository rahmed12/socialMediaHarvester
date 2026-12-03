package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.MetricsResponse;
import com.harvester.socialmediaharvester.dto.PostResponse;
import com.harvester.socialmediaharvester.model.MetricSnapshot;
import com.harvester.socialmediaharvester.model.Post;
import com.harvester.socialmediaharvester.model.PostInList;
import com.harvester.socialmediaharvester.service.PostService;

import reactor.core.publisher.Flux;

/** A Handle's Posts tab ({@code /api/handles/{id}/posts}); every role reads it. */
@RestController
public class PostController {

	private final PostService posts;

	public PostController(PostService posts) {
		this.posts = posts;
	}

	@GetMapping("/api/handles/{handleId}/posts")
	Flux<PostResponse> listOfHandle(@PathVariable long handleId) {
		return posts.findAllOfHandle(handleId).map(PostController::toResponse);
	}

	private static PostResponse toResponse(PostInList listed) {
		Post post = listed.post();
		return new PostResponse(post.id(), post.platformPostId(), post.publishedAt(), post.permalink(), post.title(),
				post.text(), post.thumbnailUrl(), post.mediaUrl(), post.durationSeconds(), post.postType(),
				post.nativeType(), post.unavailableAt(), toResponse(listed.latestMetrics()),
				listed.metricSnapshots());
	}

	private static MetricsResponse toResponse(MetricSnapshot snapshot) {
		if (snapshot == null) {
			return null;
		}
		return new MetricsResponse(snapshot.observedAt(), snapshot.label(), snapshot.views(), snapshot.likes(),
				snapshot.comments(), snapshot.shares(), snapshot.saves(), snapshot.reach(),
				snapshot.watchTimeSeconds(), snapshot.averageViewDurationSeconds());
	}
}
