package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.ReportedRateLimitState;
import com.harvester.socialmediaharvester.model.ReportedUsage;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Mono;

/** What each Platform last reported of its own Rate Limit, and until when it is paused. */
@Repository
public class ReportedRateLimitRepository {

	private final DatabaseClient database;

	public ReportedRateLimitRepository(DatabaseClient database) {
		this.database = database;
	}

	/** The Platform's state, or {@link ReportedRateLimitState#NOTHING_REPORTED} before its first report. */
	public Mono<ReportedRateLimitState> find(String platformKey) {
		return database.sql("""
				SELECT call_count_percent, total_time_percent, total_cputime_percent, reported_at, paused_until
				FROM reported_rate_limit WHERE platform_key = :platform
				""")
				.bind("platform", platformKey)
				.map(ReportedRateLimitRepository::state)
				.one()
				.defaultIfEmpty(ReportedRateLimitState.NOTHING_REPORTED);
	}

	/** Keeps the usage as the Platform's latest report, made at {@code reportedAt}. */
	public Mono<Void> saveUsage(String platformKey, ReportedUsage usage, Instant reportedAt) {
		return database.sql("""
				INSERT INTO reported_rate_limit (platform_key, call_count_percent, total_time_percent,
				    total_cputime_percent, reported_at)
				VALUES (:platform, :callCount, :totalTime, :totalCpuTime, :reportedAt)
				ON CONFLICT (platform_key) DO UPDATE SET call_count_percent = EXCLUDED.call_count_percent,
				    total_time_percent = EXCLUDED.total_time_percent,
				    total_cputime_percent = EXCLUDED.total_cputime_percent, reported_at = EXCLUDED.reported_at
				""")
				.bind("platform", platformKey)
				.bind("callCount", usage.callCount())
				.bind("totalTime", usage.totalTime())
				.bind("totalCpuTime", usage.totalCpuTime())
				.bind("reportedAt", OffsetDateTime.ofInstant(reportedAt, ZoneOffset.UTC))
				.then();
	}

	/** Pauses the Platform until {@code until}, or keeps a pause that already lasts longer. */
	public Mono<Void> pauseUntil(String platformKey, Instant until) {
		return database.sql("""
				INSERT INTO reported_rate_limit (platform_key, paused_until) VALUES (:platform, :until)
				ON CONFLICT (platform_key) DO UPDATE
				SET paused_until = GREATEST(reported_rate_limit.paused_until, EXCLUDED.paused_until)
				""")
				.bind("platform", platformKey)
				.bind("until", OffsetDateTime.ofInstant(until, ZoneOffset.UTC))
				.then();
	}

	private static ReportedRateLimitState state(Readable row) {
		Integer callCount = row.get("call_count_percent", Integer.class);
		ReportedUsage usage = callCount == null ? null : new ReportedUsage(callCount,
				row.get("total_time_percent", Integer.class), row.get("total_cputime_percent", Integer.class));
		return new ReportedRateLimitState(usage, instant(row.get("reported_at", OffsetDateTime.class)),
				instant(row.get("paused_until", OffsetDateTime.class)));
	}

	private static Instant instant(OffsetDateTime time) {
		return time == null ? null : time.toInstant();
	}
}
