package com.harvester.socialmediaharvester.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything a Harvester brings back for one Handle in one Collection Run (GLOSSARY.md). A Harvester never saves
 * anything; the core stores each payload as a Raw Payload and normalizes it.
 *
 * @param account the Handle's account counts, or {@code null} when the run stopped before reading them
 * @param posts one Public payload per Post inside the Tracking Window, then, for an Authorized Handle, one Private
 *        payload per Post the Platform gave Private Data for
 * @param calls the cost of every API call made, in order
 * @param stoppedAtRateLimit whether the Rate Limit refused a call, so the Harvest is partial
 * @param gone the Platform post ids of Tracked Posts the Platform explicitly says no longer exist; a Post merely
 *        missing from the Harvest is never in it
 * @param ownerTokenRejected whether the Platform rejected the owner's token, so the Harvest went on with Public
 *        Data only, read with the System Credential, and the Authorization no longer works
 */
public record Harvest(HarvestedPayload account, List<HarvestedPayload> posts, List<CallCost> calls,
		boolean stoppedAtRateLimit, List<String> gone, boolean ownerTokenRejected) {

	public Harvest {
		posts = List.copyOf(posts);
		calls = List.copyOf(calls);
		gone = List.copyOf(gone);
	}

	/** A Harvest whose owner's token, if it had one, worked. */
	public Harvest(HarvestedPayload account, List<HarvestedPayload> posts, List<CallCost> calls,
			boolean stoppedAtRateLimit, List<String> gone) {
		this(account, posts, calls, stoppedAtRateLimit, gone, false);
	}

	/** A Harvest in which no Post is gone and whose owner's token, if it had one, worked. */
	public Harvest(HarvestedPayload account, List<HarvestedPayload> posts, List<CallCost> calls,
			boolean stoppedAtRateLimit) {
		this(account, posts, calls, stoppedAtRateLimit, List.of());
	}

	/**
	 * The Harvest's cost against the Platform's main quota bucket, which scheduling and Manual Run estimates
	 * compare with; calls charged to another bucket, such as YouTube Analytics, are counted in that bucket only.
	 */
	public int cost() {
		return calls.stream().filter(CallCost::chargedToMainBucket).mapToInt(CallCost::units).sum();
	}

	/** Whether any payload was read with the owner's token, so the Authorization was used and worked. */
	public boolean ownerTokenUsed() {
		return allPayloads().stream().anyMatch(HarvestedPayload::fetchedWithOwnerToken);
	}

	/** The account payload, if any, then every Post's. */
	public List<HarvestedPayload> allPayloads() {
		List<HarvestedPayload> payloads = new ArrayList<>();
		if (account != null) {
			payloads.add(account);
		}
		payloads.addAll(posts);
		return payloads;
	}
}
