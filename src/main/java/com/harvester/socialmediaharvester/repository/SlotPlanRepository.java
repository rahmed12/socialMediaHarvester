package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.SchedulePush;
import com.harvester.socialmediaharvester.model.ScheduledHandleCost;
import com.harvester.socialmediaharvester.model.SlotPlacement;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * What slot staggering reads and records (ADR 0008): each scheduled Handle's run times and expected cost, and the
 * times it pushed to a later slot.
 */
@Repository
public class SlotPlanRepository {

	/** Namespace of the advisory locks that place one Platform's times one schedule at a time. */
	private static final int SLOT_PLAN_LOCKS = 38;

	private final DatabaseClient database;

	public SlotPlanRepository(DatabaseClient database) {
		this.database = database;
	}

	/**
	 * Waits until no other transaction is placing times on this Platform, and holds the Platform until this
	 * transaction ends, so two schedules saved at once don't both take the last room in a slot.
	 */
	public Mono<Void> lockPlatform(String platformKey) {
		return database.sql("SELECT pg_advisory_xact_lock(:namespace, hashtext(:platform))")
				.bind("namespace", SLOT_PLAN_LOCKS)
				.bind("platform", platformKey)
				.fetch().rowsUpdated()
				.then();
	}

	/**
	 * The scheduled Handles of the Platform that are not removed, with their last Completed scheduled run's cost: a
	 * Manual Run may have read a longer Tracking Window Override, so its cost says nothing about scheduled ones.
	 */
	public Flux<ScheduledHandleCost> scheduledHandles(String platformKey) {
		return database.sql("""
				SELECT s.handle_id, h.status, CAST(s.times AS TEXT[]) AS times,
				       (SELECT r.cost FROM collection_run r
				        WHERE r.handle_id = s.handle_id AND r.status = 'COMPLETED' AND r.cost IS NOT NULL
				          AND r.kind = 'SCHEDULED'
				        ORDER BY r.ended_at DESC LIMIT 1) AS last_completed_cost
				FROM collection_schedule s JOIN handle h ON h.id = s.handle_id
				WHERE h.platform_key = :platform AND h.status <> 'REMOVED'
				""")
				.bind("platform", platformKey)
				.map(row -> new ScheduledHandleCost(row.get("handle_id", Long.class),
						"ACTIVE".equals(row.get("status", String.class)),
						Arrays.stream(row.get("times", String[].class)).map(LocalTime::parse).toList(),
						row.get("last_completed_cost", Long.class)))
				.all();
	}

	/**
	 * Records the times just pushed and forgets the pushes of times the schedule no longer has; a push of a time the
	 * schedule keeps stays recorded.
	 */
	public Mono<Void> recordPushes(long handleId, CollectionSchedule schedule, List<SlotPlacement> placements,
			long expectedCost, Instant now) {
		String[] times = schedule.times().stream().map(LocalTime::toString).toArray(String[]::new);
		Mono<Void> forgetGone = database.sql("""
				DELETE FROM collection_schedule_push
				WHERE handle_id = :handle AND NOT (assigned_time = ANY (CAST(:times AS TIME[])))
				""")
				.bind("handle", handleId)
				.bind("times", times)
				.then();
		return forgetGone.thenMany(Flux.fromIterable(placements)
				.filter(SlotPlacement::pushed)
				.concatMap(push -> database.sql("""
						INSERT INTO collection_schedule_push (handle_id, assigned_time, requested_time, expected_cost,
						                                      pushed_at)
						VALUES (:handle, CAST(:assigned AS TIME), CAST(:requested AS TIME), :cost, :now)
						ON CONFLICT (handle_id, assigned_time) DO UPDATE SET requested_time = EXCLUDED.requested_time,
						    expected_cost = EXCLUDED.expected_cost, pushed_at = EXCLUDED.pushed_at
						""")
						.bind("handle", handleId)
						.bind("assigned", push.assigned().toString())
						.bind("requested", push.requested().toString())
						.bind("cost", expectedCost)
						.bind("now", now)
						.then()))
				.then();
	}

	/** The Handle's times that were pushed to a later slot and are still kept, earliest assigned time first. */
	public Flux<SchedulePush> pushesOf(long handleId) {
		return database.sql("""
				SELECT CAST(requested_time AS TEXT) AS requested, CAST(assigned_time AS TEXT) AS assigned,
				       expected_cost, pushed_at
				FROM collection_schedule_push WHERE handle_id = :handle ORDER BY assigned_time
				""")
				.bind("handle", handleId)
				.map(row -> new SchedulePush(LocalTime.parse(row.get("requested", String.class)),
						LocalTime.parse(row.get("assigned", String.class)), row.get("expected_cost", Long.class),
						row.get("pushed_at", Instant.class)))
				.all();
	}
}
