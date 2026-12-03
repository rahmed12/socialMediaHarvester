package com.harvester.socialmediaharvester.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.HandleSnapshot;
import com.harvester.socialmediaharvester.model.MetricSnapshot;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.Post;
import com.harvester.socialmediaharvester.model.PostContent;
import com.harvester.socialmediaharvester.model.RawPayload;
import com.harvester.socialmediaharvester.repository.HandleSnapshotRepository;
import com.harvester.socialmediaharvester.repository.MetricSnapshotRepository;
import com.harvester.socialmediaharvester.repository.PostRepository;

import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Derives the fixed fields from a stored Raw Payload (ADR 0003): a Post, updated in place, plus a Metric Snapshot,
 * or a Handle Snapshot. It reads the Platform's YAML field mappings and calls the Platform's code hook for the rest.
 * A value it can't read is left not given, with a warning.
 */
@Service
public class Normalizer {

	private static final NormalizerMapping.PostFields NO_POST_FIELDS =
			new NormalizerMapping.PostFields(null, null, null, null, null);
	private static final NormalizerMapping.MetricFields NO_METRIC_FIELDS =
			new NormalizerMapping.MetricFields(null, null, null, null, null, null, null, null);
	private static final NormalizerMapping.HandleFields NO_HANDLE_FIELDS =
			new NormalizerMapping.HandleFields(null, null);

	private final PostRepository posts;
	private final MetricSnapshotRepository metricSnapshots;
	private final HandleSnapshotRepository handleSnapshots;
	private final JsonMapper json;

	public Normalizer(PostRepository posts, MetricSnapshotRepository metricSnapshots,
			HandleSnapshotRepository handleSnapshots, JsonMapper json) {
		this.posts = posts;
		this.metricSnapshots = metricSnapshots;
		this.handleSnapshots = handleSnapshots;
		this.json = json;
	}

	/**
	 * Creates or updates the Post the payload belongs to and adds its Metric Snapshot for the payload's Collection
	 * Run, together or not at all; an Unavailable Post is left as it is, and the result is empty. Fails when the run
	 * already has a snapshot of this Post with this label.
	 */
	@Transactional
	public Mono<Post> normalizePost(RawPayload payload, Platform platform) {
		return Mono.fromSupplier(() -> json.readTree(payload.content()))
				.flatMap(content -> {
					PayloadFields fields = new PayloadFields(content,
							payload.platformKey() + " Post " + payload.platformPostId());
					PostContent postContent = postContent(fields, postFields(platform),
							platform.derivePostFields(content));
					return posts.findByPlatformKeyAndPlatformPostId(payload.platformKey(), payload.platformPostId())
							.map(known -> known.refreshedFrom(payload, postContent))
							.switchIfEmpty(Mono.fromSupplier(() -> Post.firstSeen(payload, postContent)))
							.filter(post -> !post.isUnavailable())
							.flatMap(posts::save)
							.flatMap(post -> metricSnapshots.save(metricSnapshot(post, payload, fields,
									metricFields(platform))).thenReturn(post));
				});
	}

	/** Adds the Handle Snapshot for the account payload's Collection Run. */
	@Transactional
	public Mono<HandleSnapshot> normalizeHandle(RawPayload payload, Platform platform) {
		return Mono.fromSupplier(() -> json.readTree(payload.content()))
				.map(content -> new PayloadFields(content, payload.platformKey() + " Handle " + payload.handleId()))
				.map(fields -> {
					NormalizerMapping.HandleFields paths = handleFields(platform);
					return new HandleSnapshot(null, payload.handleId(), payload.collectionRunId(), payload.label(),
							payload.id(), payload.fetchedAt(), fields.count(paths.followers()),
							fields.count(paths.postCount()));
				})
				.flatMap(handleSnapshots::save);
	}

	private static PostContent postContent(PayloadFields fields, NormalizerMapping.PostFields paths,
			DerivedPostFields derived) {
		return new PostContent(fields.instant(paths.publishedAt()), derived.permalink(), fields.text(paths.title()),
				fields.text(paths.text()), fields.text(paths.thumbnailUrl()), fields.text(paths.mediaUrl()),
				derived.durationSeconds(), derived.postType(), derived.nativeType());
	}

	private static MetricSnapshot metricSnapshot(Post post, RawPayload payload, PayloadFields fields,
			NormalizerMapping.MetricFields paths) {
		return new MetricSnapshot(null, post.id(), payload.collectionRunId(), payload.label(), payload.id(),
				payload.fetchedAt(), fields.count(paths.views()), fields.count(paths.likes()),
				fields.count(paths.comments()), fields.count(paths.shares()), fields.count(paths.saves()),
				fields.count(paths.reach()), fields.decimal(paths.watchTimeSeconds()),
				fields.decimal(paths.averageViewDurationSeconds()));
	}

	private static NormalizerMapping.PostFields postFields(Platform platform) {
		NormalizerMapping mapping = platform.normalizerMapping();
		return mapping.post() != null ? mapping.post() : NO_POST_FIELDS;
	}

	private static NormalizerMapping.MetricFields metricFields(Platform platform) {
		NormalizerMapping mapping = platform.normalizerMapping();
		return mapping.metrics() != null ? mapping.metrics() : NO_METRIC_FIELDS;
	}

	private static NormalizerMapping.HandleFields handleFields(Platform platform) {
		NormalizerMapping mapping = platform.normalizerMapping();
		return mapping.handle() != null ? mapping.handle() : NO_HANDLE_FIELDS;
	}
}
