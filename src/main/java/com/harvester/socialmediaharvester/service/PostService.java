package com.harvester.socialmediaharvester.service;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.model.PostInList;
import com.harvester.socialmediaharvester.repository.HandleRepository;
import com.harvester.socialmediaharvester.repository.PostListRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Reading Posts; the Normalizer writes them. */
@Service
public class PostService {

	private final HandleRepository handles;
	private final PostListRepository postLists;

	public PostService(HandleRepository handles, PostListRepository postLists) {
		this.handles = handles;
		this.postLists = postLists;
	}

	/** The Handle's Posts with their latest metrics, the latest published first. Fails with HandleNotFound. */
	public Flux<PostInList> findAllOfHandle(long handleId) {
		return handles.findNotRemoved(handleId)
				.switchIfEmpty(Mono.error(HandleNotFoundException::new))
				.thenMany(postLists.findAllOfHandle(handleId));
	}
}
