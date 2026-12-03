package com.harvester.socialmediaharvester.client;

import java.util.Optional;

import reactor.core.publisher.Mono;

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
}
