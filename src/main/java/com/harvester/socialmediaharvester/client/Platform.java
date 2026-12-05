package com.harvester.socialmediaharvester.client;

import java.util.List;
import java.util.Optional;

import com.harvester.socialmediaharvester.model.CountedRateLimit;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.DerivedMetricFields;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformFlag;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.Retention;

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
	 * Handle. Each call it makes is charged to {@code rateLimit} first, as a Harvester's are. Fails with
	 * {@code PlatformRateLimitReachedException}, making no call, when the counter refuses one, with
	 * {@code PlatformCallFailedException} when the Platform can't be asked, and with
	 * {@code AccountNotCollectableException} when the app may not collect that account yet.
	 */
	Mono<String> lookUpAccountId(String handleName, RateLimitCounter rateLimit);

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

	/**
	 * Every quota bucket the core counts for this Platform: {@link #countedRateLimit()}, the main one, first, then
	 * any other the Harvester charges by name through {@link RateLimitCounter#charge(String, int)}.
	 */
	default List<CountedRateLimit> countedRateLimits() {
		return countedRateLimit().map(List::of).orElse(List.of());
	}

	/**
	 * The switches of the settings file the Rate Limits screen shows, such as Facebook's public-pages flag; none by
	 * default.
	 */
	default List<PlatformFlag> flags() {
		return List.of();
	}

	/** Collects one Handle's Posts and account counts. */
	PlatformHarvester harvester();

	/** How many days back a Collection Run looks when nothing else is set, from the settings file. */
	int defaultTrackingWindowDays();

	/** How long the Platform's data is kept, from the settings file; the daily purge applies it (ADR 0009). */
	Retention retention();

	/** The default Collection Schedule of a new Handle and how many runs may run at once, from the settings file. */
	PlatformScheduling scheduling();

	/** Where the Normalizer finds each fixed field in this Platform's Raw Payloads, from the settings file. */
	NormalizerMapping normalizerMapping();

	/**
	 * The Normalizer's code hook: the Post fields one Post's Raw Payload can't give through a YAML path. A value it
	 * can't read is left {@code null} with a warning.
	 */
	DerivedPostFields derivePostFields(JsonNode postPayload);

	/**
	 * The Normalizer's code hook for metrics: the values one Post's Raw Payload of this label gives in a form a YAML
	 * path can't read, such as minutes where the field holds seconds. A value it gives replaces the YAML one.
	 */
	default DerivedMetricFields deriveMetricFields(JsonNode postPayload, DataLabel label) {
		return DerivedMetricFields.NONE;
	}
}
