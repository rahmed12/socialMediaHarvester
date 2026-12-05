package com.harvester.socialmediaharvester.repository;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.DayRule;
import com.harvester.socialmediaharvester.model.DayRuleKind;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.HandleSchedule;
import com.harvester.socialmediaharvester.model.HandleStatus;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Collection Schedules, mapped by hand: times are a {@code TIME[]} and each day rule fills only its own columns.
 */
@Repository
public class CollectionScheduleRepository {

	private static final String SELECT = """
			SELECT s.handle_id, h.platform_key, CAST(s.times AS TEXT[]) AS times, s.day_rule, s.weekdays,
			       s.month_days, s.every_days, s.start_date, s.next_run_at
			FROM collection_schedule s JOIN handle h ON h.id = s.handle_id
			""";

	private static final String UPSERT = """
			INSERT INTO collection_schedule (handle_id, times, day_rule, weekdays, month_days, every_days, start_date,
			                                 next_run_at)
			VALUES (:handle, CAST(:times AS TIME[]), :dayRule, :weekdays, :monthDays, :everyDays, :startDate,
			        :nextRunAt)
			""";

	private final DatabaseClient database;

	public CollectionScheduleRepository(DatabaseClient database) {
		this.database = database;
	}

	public Mono<HandleSchedule> find(long handleId) {
		return database.sql(SELECT + " WHERE s.handle_id = :handle")
				.bind("handle", handleId)
				.map(CollectionScheduleRepository::handleSchedule)
				.one();
	}

	/** Gives the Handle this schedule unless it has one already; emits whether it was given. */
	public Mono<Boolean> insertIfAbsent(long handleId, CollectionSchedule schedule, Instant nextRunAt) {
		return bindSchedule(database.sql(UPSERT + " ON CONFLICT (handle_id) DO NOTHING"), handleId, schedule,
				nextRunAt)
				.fetch().rowsUpdated()
				.map(rows -> rows > 0);
	}

	public Mono<Void> save(long handleId, CollectionSchedule schedule, Instant nextRunAt) {
		return bindSchedule(database.sql(UPSERT + """
				ON CONFLICT (handle_id) DO UPDATE SET times = EXCLUDED.times, day_rule = EXCLUDED.day_rule,
				    weekdays = EXCLUDED.weekdays, month_days = EXCLUDED.month_days, every_days = EXCLUDED.every_days,
				    start_date = EXCLUDED.start_date, next_run_at = EXCLUDED.next_run_at
				"""), handleId, schedule, nextRunAt)
				.then();
	}

	/**
	 * The schedules of active Handles whose next run is due by {@code now}, locked for this transaction; schedules
	 * another app instance has locked are skipped.
	 */
	public Flux<HandleSchedule> lockDue(Instant now) {
		return database.sql(SELECT + """
				WHERE s.next_run_at <= :now AND h.status = 'ACTIVE'
				ORDER BY s.next_run_at
				FOR UPDATE OF s SKIP LOCKED
				""")
				.bind("now", now)
				.map(CollectionScheduleRepository::handleSchedule)
				.all();
	}

	/** The schedules of active Handles. */
	public Flux<HandleSchedule> findOfActiveHandles() {
		return database.sql(SELECT + " WHERE h.status = 'ACTIVE'")
				.map(CollectionScheduleRepository::handleSchedule)
				.all();
	}

	public Mono<Void> setNextRunAt(long handleId, Instant nextRunAt) {
		return database.sql("UPDATE collection_schedule SET next_run_at = :next WHERE handle_id = :handle")
				.bind("next", nextRunAt)
				.bind("handle", handleId)
				.then();
	}

	/** Handles not removed that have no Collection Schedule yet, such as those added before schedules existed. */
	public Flux<Handle> handlesWithoutSchedule() {
		return database.sql("""
				SELECT h.* FROM handle h
				WHERE h.status <> 'REMOVED'
				  AND NOT EXISTS (SELECT 1 FROM collection_schedule s WHERE s.handle_id = h.id)
				""")
				.map(row -> new Handle(row.get("id", Long.class), row.get("brand_id", Long.class),
						row.get("platform_key", String.class), row.get("platform_account_id", String.class),
						row.get("name", String.class), HandleStatus.valueOf(row.get("status", String.class)),
						row.get("created_at", Instant.class), row.get("tracking_window_days", Integer.class)))
				.all();
	}

	private static GenericExecuteSpec bindSchedule(GenericExecuteSpec statement, long handleId,
			CollectionSchedule schedule, Instant nextRunAt) {
		DayRule dayRule = schedule.dayRule();
		String[] times = schedule.times().stream().map(LocalTime::toString).toArray(String[]::new);
		GenericExecuteSpec bound = statement.bind("handle", handleId)
				.bind("times", times)
				.bind("dayRule", dayRule.kind().name())
				.bind("nextRunAt", nextRunAt);
		bound = dayRule instanceof DayRule.Weekdays weekdays
				? bound.bind("weekdays", weekdays.days().stream().sorted().map(DayOfWeek::name).toArray(String[]::new))
				: bound.bindNull("weekdays", String[].class);
		bound = dayRule instanceof DayRule.MonthDays monthDays
				? bound.bind("monthDays", monthDays.days().toArray(Integer[]::new))
				: bound.bindNull("monthDays", Integer[].class);
		if (dayRule instanceof DayRule.EveryNDays everyNDays) {
			return bound.bind("everyDays", everyNDays.days()).bind("startDate", everyNDays.startDate());
		}
		return bound.bindNull("everyDays", Integer.class).bindNull("startDate", LocalDate.class);
	}

	private static HandleSchedule handleSchedule(Readable row) {
		List<LocalTime> times = Arrays.stream(row.get("times", String[].class)).map(LocalTime::parse).toList();
		String[] weekdays = row.get("weekdays", String[].class);
		Integer[] monthDays = row.get("month_days", Integer[].class);
		DayRule dayRule = DayRule.of(DayRuleKind.valueOf(row.get("day_rule", String.class)),
				weekdays == null ? null : Arrays.stream(weekdays).map(DayOfWeek::valueOf).toList(),
				monthDays == null ? null : Arrays.asList(monthDays), row.get("every_days", Integer.class),
				row.get("start_date", LocalDate.class));
		return new HandleSchedule(row.get("handle_id", Long.class), row.get("platform_key", String.class),
				new CollectionSchedule(times, dayRule), row.get("next_run_at", Instant.class));
	}
}
