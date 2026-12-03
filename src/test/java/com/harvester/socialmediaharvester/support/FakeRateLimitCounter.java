package com.harvester.socialmediaharvester.support;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.harvester.socialmediaharvester.client.RateLimitCounter;

import reactor.core.publisher.Mono;

/** A {@link RateLimitCounter} that allows a set number of calls, then refuses, and remembers every charge. */
public final class FakeRateLimitCounter implements RateLimitCounter {

	private final int callsAllowed;
	private final List<Integer> charged = new CopyOnWriteArrayList<>();

	private FakeRateLimitCounter(int callsAllowed) {
		this.callsAllowed = callsAllowed;
	}

	public static FakeRateLimitCounter unlimited() {
		return new FakeRateLimitCounter(Integer.MAX_VALUE);
	}

	public static FakeRateLimitCounter allowing(int calls) {
		return new FakeRateLimitCounter(calls);
	}

	@Override
	public Mono<Boolean> charge(int units) {
		return Mono.fromSupplier(() -> {
			if (charged.size() >= callsAllowed) {
				return false;
			}
			charged.add(units);
			return true;
		});
	}

	/** The units of every charge that was allowed, in order. */
	public List<Integer> charged() {
		return List.copyOf(charged);
	}
}
