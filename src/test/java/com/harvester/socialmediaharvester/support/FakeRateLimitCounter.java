package com.harvester.socialmediaharvester.support;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.ReportedUsage;

import reactor.core.publisher.Mono;

/**
 * A {@link RateLimitCounter} that allows a set number of calls, then refuses, and remembers every charge and every
 * report a Harvester passes on.
 */
public final class FakeRateLimitCounter implements RateLimitCounter {

	private final int callsAllowed;
	private final List<Integer> charged = new CopyOnWriteArrayList<>();
	private final List<ReportedUsage> reportedUsages = new CopyOnWriteArrayList<>();
	private final AtomicInteger limitReachedReports = new AtomicInteger();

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

	@Override
	public Mono<Void> reportUsage(ReportedUsage usage) {
		return Mono.fromRunnable(() -> reportedUsages.add(usage));
	}

	@Override
	public Mono<Void> reportLimitReached() {
		return Mono.fromRunnable(limitReachedReports::incrementAndGet);
	}

	/** Every usage the Harvester passed on, in order. */
	public List<ReportedUsage> reportedUsages() {
		return List.copyOf(reportedUsages);
	}

	/** How often the Harvester said the Platform refused a call for its Rate Limit. */
	public int limitReachedReports() {
		return limitReachedReports.get();
	}
}
