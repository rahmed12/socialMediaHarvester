package com.harvester.socialmediaharvester.service;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.DerivedMetricFields;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.HandleSnapshot;
import com.harvester.socialmediaharvester.model.MetricSnapshot;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.NormalizerRerun;
import com.harvester.socialmediaharvester.model.Post;
import com.harvester.socialmediaharvester.model.PostContent;
import com.harvester.socialmediaharvester.model.RawPayload;
import com.harvester.socialmediaharvester.repository.HandleSnapshotRepository;
import com.harvester.socialmediaharvester.repository.MetricSnapshotRepository;
import com.harvester.socialmediaharvester.repository.PostRepository;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Derives the fixed fields from a stored Raw Payload (ADR 0003): a Post, updated in place, plus a Metric Snapshot,
 * or a Handle Snapshot. It reads the Platform's YAML field mappings and calls the Platform's code hook for the rest.
 * A value it can't read is left not given, with a warning. It runs inline during a Collection Run, and again over
 * the Raw Payloads that remain when an Admin re-runs it ({@link NormalizerRerunService}).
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
	 * Run, together or not at all; an Unavailable Post is left as it is, and the result is empty. Private Data carries
	 * metrics only: it adds the Private Metric Snapshot of a Post its Public Data already created and leaves the Post
	 * as it is. Fails when the run already has a snapshot of this Post with this label, and for Private Data of a
	 * Post not yet known.
	 */
	@Transactional
	public Mono<Post> normalizePost(RawPayload payload, Platform platform) {
		return Mono.fromSupplier(() -> json.readTree(payload.content()))
				.flatMap(content -> {
					PayloadFields fields = postPayloadFields(payload, content);
					Mono<Post> knownPost = posts.findByPlatformKeyAndPlatformPostId(payload.platformKey(),
							payload.platformPostId());
					if (payload.label() == DataLabel.PRIVATE) {
						return knownPost
								.switchIfEmpty(Mono.error(() -> new IllegalStateException(
										"Private Data of a Post with no Public Data yet")))
								.filter(post -> !post.isUnavailable())
								.flatMap(post -> metricSnapshots.save(metricSnapshot(null, post.id(), payload, fields,
										content, platform)).thenReturn(post));
					}
					PostContent postContent = postContent(fields, postFields(platform),
							platform.derivePostFields(content));
					return knownPost
							.map(known -> known.refreshedFrom(payload, postContent))
							.switchIfEmpty(Mono.fromSupplier(() -> Post.firstSeen(payload, postContent)))
							.filter(post -> !post.isUnavailable())
							.flatMap(posts::save)
							.flatMap(post -> metricSnapshots.save(metricSnapshot(null, post.id(), payload, fields,
									content, platform)).thenReturn(post));
				});
	}

	/** Adds the Handle Snapshot for the account payload's Collection Run. */
	@Transactional
	public Mono<HandleSnapshot> normalizeHandle(RawPayload payload, Platform platform) {
		return Mono.fromSupplier(() -> json.readTree(payload.content()))
				.map(content -> handleSnapshot(null, payload, handlePayloadFields(payload, content), platform))
				.flatMap(handleSnapshots::save);
	}

	/**
	 * Re-derives in place every row derived from the Raw Payload, with the Platform's current mapping: the Post whose
	 * latest Raw Payload it is plus the Metric Snapshots it gave, or the Handle Snapshots it gave. Adds and removes
	 * no row, so doing it twice gives the same rows.
	 */
	@Transactional
	public Mono<NormalizerRerun> rederive(RawPayload payload, Platform platform) {
		return Mono.fromSupplier(() -> json.readTree(payload.content()))
				.flatMap(content -> payload.platformPostId() == null
						? rederiveHandleSnapshots(payload, content, platform)
						: rederivePostAndMetricSnapshots(payload, content, platform));
	}

	private Mono<NormalizerRerun> rederivePostAndMetricSnapshots(RawPayload payload, JsonNode content,
			Platform platform) {
		PayloadFields fields = postPayloadFields(payload, content);
		Mono<Long> postsRederived = posts.findByLatestRawPayloadId(payload.id())
				.map(post -> post.rederived(postContent(fields, postFields(platform),
						platform.derivePostFields(content))))
				.flatMap(posts::save)
				.map(rederived -> 1L)
				.defaultIfEmpty(0L);
		Mono<Long> snapshotsRederived = metricSnapshots.findAllByRawPayloadId(payload.id())
				.map(snapshot -> metricSnapshot(snapshot.id(), snapshot.postId(), payload, fields, content,
						platform))
				.concatMap(metricSnapshots::save)
				.count();
		return postsRederived.flatMap(postCount -> snapshotsRederived
				.map(snapshotCount -> new NormalizerRerun(1, postCount, snapshotCount, 0)));
	}

	private Mono<NormalizerRerun> rederiveHandleSnapshots(RawPayload payload, JsonNode content, Platform platform) {
		PayloadFields fields = handlePayloadFields(payload, content);
		return handleSnapshots.findAllByRawPayloadId(payload.id())
				.map(snapshot -> handleSnapshot(snapshot.id(), payload, fields, platform))
				.concatMap(handleSnapshots::save)
				.count()
				.map(snapshotCount -> new NormalizerRerun(1, 0, 0, snapshotCount));
	}

	private static PayloadFields postPayloadFields(RawPayload payload, JsonNode content) {
		return new PayloadFields(content, payload.platformKey() + " Post " + payload.platformPostId());
	}

	private static PayloadFields handlePayloadFields(RawPayload payload, JsonNode content) {
		return new PayloadFields(content, payload.platformKey() + " Handle " + payload.handleId());
	}

	private static HandleSnapshot handleSnapshot(Long id, RawPayload payload, PayloadFields fields,
			Platform platform) {
		NormalizerMapping.HandleFields paths = handleFields(platform);
		return new HandleSnapshot(id, payload.handleId(), payload.collectionRunId(), payload.label(), payload.id(),
				payload.fetchedAt(), fields.count(paths.followers()), fields.count(paths.postCount()));
	}

	private static PostContent postContent(PayloadFields fields, NormalizerMapping.PostFields paths,
			DerivedPostFields derived) {
		String text = derived.text() != null ? derived.text() : fields.text(paths.text());
		String thumbnailUrl = derived.thumbnailUrl() != null ? derived.thumbnailUrl()
				: fields.text(paths.thumbnailUrl());
		return new PostContent(fields.instant(paths.publishedAt()), derived.permalink(), fields.text(paths.title()),
				text, thumbnailUrl, fields.text(paths.mediaUrl()),
				derived.durationSeconds(), derived.postType(), derived.nativeType());
	}

	/** The payload's label picks the mapping: Public and Private payloads of a Platform differ in shape. */
	private static MetricSnapshot metricSnapshot(Long id, long postId, RawPayload payload, PayloadFields fields,
			JsonNode content, Platform platform) {
		NormalizerMapping.MetricFields paths = metricFields(platform, payload.label());
		DerivedMetricFields derived = platform.deriveMetricFields(content, payload.label());
		BigDecimal watchTimeSeconds = derived.watchTimeSeconds() != null ? derived.watchTimeSeconds()
				: fields.decimal(paths.watchTimeSeconds());
		Long likes = derived.likes() != null ? derived.likes() : fields.count(paths.likes());
		return new MetricSnapshot(id, postId, payload.collectionRunId(), payload.label(), payload.id(),
				payload.fetchedAt(), fields.count(paths.views()), likes,
				fields.count(paths.comments()), fields.count(paths.shares()), fields.count(paths.saves()),
				fields.count(paths.reach()), watchTimeSeconds, fields.decimal(paths.averageViewDurationSeconds()),
				payload.authorizationId());
	}

	private static NormalizerMapping.PostFields postFields(Platform platform) {
		NormalizerMapping mapping = platform.normalizerMapping();
		return mapping.post() != null ? mapping.post() : NO_POST_FIELDS;
	}

	private static NormalizerMapping.MetricFields metricFields(Platform platform, DataLabel label) {
		NormalizerMapping mapping = platform.normalizerMapping();
		NormalizerMapping.MetricFields paths = label == DataLabel.PRIVATE ? mapping.privateMetrics()
				: mapping.metrics();
		return paths != null ? paths : NO_METRIC_FIELDS;
	}

	private static NormalizerMapping.HandleFields handleFields(Platform platform) {
		NormalizerMapping mapping = platform.normalizerMapping();
		return mapping.handle() != null ? mapping.handle() : NO_HANDLE_FIELDS;
	}
}
