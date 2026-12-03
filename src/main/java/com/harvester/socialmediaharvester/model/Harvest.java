package com.harvester.socialmediaharvester.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything a Harvester brings back for one Handle in one Collection Run (GLOSSARY.md). A Harvester never saves
 * anything; the core stores each payload as a Raw Payload and normalizes it.
 *
 * @param account the Handle's account counts, or {@code null} when the run stopped before reading them
 * @param posts one payload per Post inside the Tracking Window
 * @param calls the cost of every API call made, in order
 * @param stoppedAtRateLimit whether the Rate Limit refused a call, so the Harvest is partial
 */
public record Harvest(HarvestedPayload account, List<HarvestedPayload> posts, List<CallCost> calls,
		boolean stoppedAtRateLimit) {

	public Harvest {
		posts = List.copyOf(posts);
		calls = List.copyOf(calls);
	}

	/** The total cost of the Harvest against the Platform's Rate Limit. */
	public int cost() {
		return calls.stream().mapToInt(CallCost::units).sum();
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
