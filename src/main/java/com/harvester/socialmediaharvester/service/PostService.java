package com.harvester.socialmediaharvester.service;

import java.time.Clock;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.config.PostListProperties;
import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.exception.PageSizeOutOfRangeException;
import com.harvester.socialmediaharvester.exception.PostNotFoundException;
import com.harvester.socialmediaharvester.exception.PublishedRangeReversedException;
import com.harvester.socialmediaharvester.model.ListPage;
import com.harvester.socialmediaharvester.model.PostDetail;
import com.harvester.socialmediaharvester.model.PostFilter;
import com.harvester.socialmediaharvester.model.PostInList;
import com.harvester.socialmediaharvester.model.RawPayload;
import com.harvester.socialmediaharvester.model.TrackingWindows;
import com.harvester.socialmediaharvester.repository.HandleRepository;
import com.harvester.socialmediaharvester.repository.MetricSnapshotRepository;
import com.harvester.socialmediaharvester.repository.PostListRepository;
import com.harvester.socialmediaharvester.repository.RawPayloadRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Reading Posts; the Normalizer writes them. A Post is Tracked while it is inside its Platform's default Tracking
 * Window as of now, Frozen after, and Unavailable once its Platform said it is gone.
 */
@Service
public class PostService {

	private final HandleRepository handles;
	private final PostListRepository postLists;
	private final MetricSnapshotRepository metricSnapshots;
	private final RawPayloadRepository rawPayloads;
	private final PlatformRegistry platforms;
	private final PostListProperties paging;
	private final Clock clock;

	public PostService(HandleRepository handles, PostListRepository postLists,
			MetricSnapshotRepository metricSnapshots, RawPayloadRepository rawPayloads, PlatformRegistry platforms,
			PostListProperties paging, Clock clock) {
		this.handles = handles;
		this.postLists = postLists;
		this.metricSnapshots = metricSnapshots;
		this.rawPayloads = rawPayloads;
		this.platforms = platforms;
		this.paging = paging;
		this.clock = clock;
	}

	/**
	 * One page of the Posts the filter lets through. Fails with PageSizeOutOfRange, with PublishedRangeReversed, and
	 * with HandleNotFound when the filter names a Handle that is missing or removed.
	 *
	 * @param pageSize the Posts per page, or {@code null} for the default
	 */
	public Flux<PostInList> find(PostFilter filter, int pageNumber, Integer pageSize) {
		int size = pageSize == null ? paging.defaultPageSize() : pageSize;
		if (pageNumber < 0 || size < 1 || size > paging.maxPageSize()) {
			return Flux.error(new PageSizeOutOfRangeException(paging.maxPageSize()));
		}
		if (filter.publishedRangeReversed()) {
			return Flux.error(new PublishedRangeReversedException(filter.publishedFrom(), filter.publishedTo()));
		}
		Mono<Void> handleExists = filter.handleId() == null
				? Mono.empty()
				: handles.findNotRemoved(filter.handleId())
						.switchIfEmpty(Mono.error(HandleNotFoundException::new))
						.then();
		return handleExists.thenMany(Flux.defer(
				() -> postLists.findAll(filter, trackingWindowsNow(), new ListPage(pageNumber, size))));
	}

	/** The Post with every Metric Snapshot, the oldest first. Fails with PostNotFound. */
	public Mono<PostDetail> findOne(long postId) {
		return listed(postId)
				.flatMap(listed -> metricSnapshots.findByPostIdOrderByObservedAtAscIdAsc(postId)
						.collectList()
						.map(snapshots -> new PostDetail(listed, snapshots)));
	}

	/** The Raw Payload the Post was last derived from; only Admins may read it (SecurityConfig). */
	public Mono<RawPayload> latestRawPayload(long postId) {
		return listed(postId).then(rawPayloads.findLatestOfPost(postId));
	}

	private Mono<PostInList> listed(long postId) {
		return Mono.defer(() -> postLists.findOne(postId, trackingWindowsNow()))
				.switchIfEmpty(Mono.error(PostNotFoundException::new));
	}

	private TrackingWindows trackingWindowsNow() {
		return new TrackingWindows(platforms.defaultTrackingWindowDays(), clock.instant());
	}
}
