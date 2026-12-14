package com.harvester.socialmediaharvester.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.exception.PlatformSwitchedOffException;
import com.harvester.socialmediaharvester.exception.UnknownPlatformException;
import com.harvester.socialmediaharvester.model.PlatformDescription;
import com.harvester.socialmediaharvester.model.PlatformFlagOf;

/**
 * Every Platform plug-in, found by its string key ({@code youtube}). Platforms are Spring beans, not an enum: a new
 * one plugs in as its own package without a change here (ADR 0004).
 */
@Service
public class PlatformRegistry {

	private final Map<String, Platform> platformsByKey;

	public PlatformRegistry(List<Platform> platforms) {
		this.platformsByKey = platforms.stream()
				.collect(Collectors.toUnmodifiableMap(Platform::key, Function.identity()));
	}

	/** Every Platform, switched on or off, by name. */
	public List<PlatformDescription> describeAll() {
		return platformsByKey.values().stream()
				.map(platform -> new PlatformDescription(platform.key(), platform.displayName(), platform.enabled()))
				.sorted(Comparator.comparing(PlatformDescription::name))
				.toList();
	}

	/** Every Platform, switched on or off, by name: retention applies to data already collected either way. */
	public List<Platform> all() {
		return platformsByKey.values().stream()
				.sorted(Comparator.comparing(Platform::displayName))
				.toList();
	}

	private Optional<Platform> find(String key) {
		return Optional.ofNullable(platformsByKey.get(key));
	}

	/**
	 * The Platform to collect from or look up on. Fails with {@link UnknownPlatformException} or, when its settings
	 * file switches it off, {@link PlatformSwitchedOffException}.
	 */
	public Platform switchedOn(String key) {
		Platform platform = find(key).orElseThrow(UnknownPlatformException::new);
		if (!platform.enabled()) {
			throw new PlatformSwitchedOffException(platform.displayName());
		}
		return platform;
	}

	/**
	 * The Platform, switched on or off, for work on data already collected that calls no Platform API. Fails with
	 * {@link UnknownPlatformException}.
	 */
	public Platform known(String key) {
		return find(key).orElseThrow(UnknownPlatformException::new);
	}

	/** The Platform with this key when it is known and switched on; empty otherwise. */
	public Optional<Platform> findSwitchedOn(String key) {
		return find(key).filter(Platform::enabled);
	}

	/** Every switched-on Platform, by key. */
	public List<Platform> allSwitchedOn() {
		return platformsByKey.values().stream()
				.filter(Platform::enabled)
				.sorted(Comparator.comparing(Platform::key))
				.toList();
	}

	/** The switched-on Platforms an owner can grant Authorizations on: one Connect option each, by name. */
	public List<PlatformDescription> withPlatformLogin() {
		return describeAll().stream()
				.filter(PlatformDescription::enabled)
				.filter(platform -> platformsByKey.get(platform.key()).platformLogin().isPresent())
				.toList();
	}

	/** The Platforms, switched on or off, whose Rate Limit the app counts in its ledger, by name. */
	public List<Platform> withCountedRateLimit() {
		return platformsByKey.values().stream()
				.filter(platform -> platform.countedRateLimit().isPresent())
				.sorted(Comparator.comparing(Platform::displayName))
				.toList();
	}

	/** Every Platform's switches for the Rate Limits screen, by Platform name, with the Platform each belongs to. */
	public List<PlatformFlagOf> flagsOfAll() {
		return platformsByKey.values().stream()
				.sorted(Comparator.comparing(Platform::displayName))
				.flatMap(platform -> platform.flags().stream()
						.map(flag -> new PlatformFlagOf(platform.key(), platform.displayName(), flag)))
				.toList();
	}

	/**
	 * The Platform Login of a switched-on Platform. Fails like {@link #switchedOn}, and with
	 * {@link UnknownPlatformException} when the Platform has no Platform Login.
	 */
	public PlatformLogin platformLoginFor(String key) {
		return switchedOn(key).platformLogin().orElseThrow(UnknownPlatformException::new);
	}

	/** Every Platform's default Tracking Window in days, by key. */
	public Map<String, Integer> defaultTrackingWindowDays() {
		return platformsByKey.values().stream()
				.collect(Collectors.toUnmodifiableMap(Platform::key, Platform::defaultTrackingWindowDays));
	}

	/** The Platform's name, or its key when no plug-in has it any more. */
	public String displayName(String key) {
		return find(key).map(Platform::displayName).orElse(key);
	}
}
