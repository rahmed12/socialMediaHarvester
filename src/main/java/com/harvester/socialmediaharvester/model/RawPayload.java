package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * A stored Raw Payload: a Post's or a Handle's part of one fetch, unchanged, and the source of truth the Normalizer
 * derives from (ADR 0003). Its {@code content} is JSON, stored as {@code jsonb}.
 *
 * @param platformPostId the Post's id on its Platform, or {@code null} for the Handle's account payload
 * @param authorizationId the Authorization whose owner's token fetched it, or {@code null} when the System
 *        Credential did; Private Data always has one
 */
public record RawPayload(Long id, long collectionRunId, long handleId, String platformKey, String platformPostId,
		DataLabel label, String endpoint, String apiVersion, Instant fetchedAt, String content, Long authorizationId) {

	/** {@code authorizationId} is the Handle's Authorization the run used, or {@code null} for a plain Handle. */
	public static RawPayload of(CollectionRun run, Handle handle, HarvestedPayload fetched, Long authorizationId) {
		return new RawPayload(null, run.id(), handle.id(), handle.platformKey(), fetched.platformPostId(),
				fetched.label(), fetched.endpoint(), fetched.apiVersion(), fetched.fetchedAt(), fetched.content(),
				fetched.fetchedWithOwnerToken() ? authorizationId : null);
	}

	public RawPayload withId(long newId) {
		return new RawPayload(newId, collectionRunId, handleId, platformKey, platformPostId, label, endpoint,
				apiVersion, fetchedAt, content, authorizationId);
	}
}
