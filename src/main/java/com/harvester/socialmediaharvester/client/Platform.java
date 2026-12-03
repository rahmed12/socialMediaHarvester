package com.harvester.socialmediaharvester.client;

import java.util.Optional;

import com.harvester.socialmediaharvester.model.CountedRateLimit;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * One Platform plug-in, a Spring bean in its own {@code platform.<key>} package. The core finds it by
 * {@link #key()} through {@code service.PlatformRegistry} and never imports a Platform package (ADR 0004).
 */
public interface Platform {

	/** The string the core knows this Platform by, such as {@code youtube}; stored on every Handle. */
	String key();

	/** The Platform's name as people write it, such as {@code YouTube}. */
	String displayName();

	/** Whether the Platform is switched on in its settings file. */
	boolean enabled();

	/**
	 * The Platform's account id for a Handle name (e.g. {@code @NBA}), or empty when the Platform knows no such
	 * Handle. Fails with {@code PlatformCallFailedException} when the Platform can't be asked.
	 */
	Mono<String> lookUpAccountId(String handleName);

	/** The Platform Login owners grant Authorizations through, when the Platform has one. */
	default Optional<PlatformLogin> login() {
		return Optional.empty();
	}

	/**
	 * The Rate Limit the core counts in its own ledger for this Platform, from the settings file, or empty when the
	 * Platform's limit isn't counted by the app.
	 */
	default Optional<CountedRateLimit> countedRateLimit() {
		return Optional.empty();
	}

	/**
	 * The Rate Limit this Platform reports itself after every call, with the thresholds at which runs pause, from the
	 * settings file, or empty when the Platform reports none. The Harvester passes each report on to its
	 * {@link RateLimitCounter}.
	 */
	default Optional<ReportedRateLimit> reportedRateLimit() {
		return Optional.empty();
	}

	/** Collects one Handle's Posts and account counts. */
	PlatformHarvester harvester();

	/** How many days back a Collection Run looks when nothing else is set, from the settings file. */
	int defaultTrackingWindowDays();

	/** The default Collection Schedule of a new Handle and how many runs may run at once, from the settings file. */
	PlatformScheduling scheduling();

	/** Where the Normalizer finds each fixed field in this Platform's Raw Payloads, from the settings file. */
	NormalizerMapping normalizerMapping();

	/**
	 * The Normalizer's code hook: the Post fields one Post's Raw Payload can't give through a YAML path. A value it
	 * can't read is left {@code null} with a warning.
	 */
	DerivedPostFields derivePostFields(JsonNode postPayload);
}
