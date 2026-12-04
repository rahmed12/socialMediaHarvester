package com.harvester.socialmediaharvester.support;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.r2dbc.core.DatabaseClient;

import reactor.core.publisher.Mono;

/**
 * Empties every table except Flyway's history and restarts every sequence, in one round trip: {@code DELETE} from
 * each table, children before the tables they reference, then {@code setval}. {@code TRUNCATE} made PostgreSQL
 * rebuild every table before every test, about 70 ms against 1.5 ms. The tables, their foreign keys and the
 * sequences are read from the catalog once per test context, so a table a new migration adds is emptied too.
 */
public final class DatabaseReset {

	private static final String TABLES = """
			SELECT quote_ident(tablename) AS name FROM pg_tables
			WHERE schemaname = current_schema() AND tablename <> :history
			""";
	private static final String FOREIGN_KEYS = """
			SELECT quote_ident(child.relname) AS child, quote_ident(parent.relname) AS parent
			FROM pg_constraint c
			JOIN pg_class child ON child.oid = c.conrelid
			JOIN pg_class parent ON parent.oid = c.confrelid
			WHERE c.contype = 'f' AND c.connamespace = current_schema()::regnamespace
			""";
	private static final String SEQUENCE_RESTARTS = """
			SELECT format('setval(%L, %s, false)', quote_ident(sequencename), start_value) AS restart
			FROM pg_sequences WHERE schemaname = current_schema()
			""";

	private final DatabaseClient database;
	private final Mono<String> resetStatements;

	DatabaseReset(DatabaseClient database, String flywayHistory) {
		this.database = database;
		this.resetStatements = Mono.zip(tables(flywayHistory), foreignKeys(), sequenceRestarts())
				.map(catalog -> resetStatements(catalog.getT1(), catalog.getT2(), catalog.getT3()))
				.cache();
	}

	/** Leaves every table except Flyway's history empty, and the next id of every table its first. */
	public Mono<Void> emptyEveryTable() {
		return resetStatements.flatMap(statements -> database.sql(statements).then());
	}

	record ForeignKey(String child, String parent) {
	}

	/**
	 * One simple query, which PostgreSQL runs as one transaction. A table in a foreign-key cycle can't be emptied
	 * before the others, so the cycle is truncated last; the schema has none today.
	 */
	static String resetStatements(Collection<String> tables, Collection<ForeignKey> foreignKeys,
			List<String> sequenceRestarts) {
		List<String> statements = new ArrayList<>();
		Set<String> remaining = new TreeSet<>(tables);
		Optional<String> unreferenced;
		while ((unreferenced = firstUnreferenced(remaining, foreignKeys)).isPresent()) {
			statements.add("DELETE FROM " + unreferenced.get());
			remaining.remove(unreferenced.get());
		}
		if (!remaining.isEmpty()) {
			statements.add("TRUNCATE " + String.join(", ", remaining) + " CASCADE");
		}
		if (!sequenceRestarts.isEmpty()) {
			statements.add("SELECT " + String.join(", ", sequenceRestarts));
		}
		return String.join("; ", statements);
	}

	private static Optional<String> firstUnreferenced(Set<String> remaining, Collection<ForeignKey> foreignKeys) {
		return remaining.stream()
				.filter(table -> !referencedByAnother(table, remaining, foreignKeys))
				.findFirst();
	}

	/**
	 * A table referencing itself doesn't count: one {@code DELETE} removes all its rows, and PostgreSQL checks a
	 * {@code NO ACTION} reference only once the statement ends.
	 */
	private static boolean referencedByAnother(String table, Set<String> remaining,
			Collection<ForeignKey> foreignKeys) {
		return foreignKeys.stream().anyMatch(key -> key.parent().equals(table) && !key.child().equals(table)
				&& remaining.contains(key.child()));
	}

	private Mono<List<String>> tables(String flywayHistory) {
		return database.sql(TABLES).bind("history", flywayHistory)
				.map(row -> row.get("name", String.class))
				.all()
				.collectList();
	}

	private Mono<List<ForeignKey>> foreignKeys() {
		return database.sql(FOREIGN_KEYS)
				.map(row -> new ForeignKey(row.get("child", String.class), row.get("parent", String.class)))
				.all()
				.collectList();
	}

	private Mono<List<String>> sequenceRestarts() {
		return database.sql(SEQUENCE_RESTARTS)
				.map(row -> row.get("restart", String.class))
				.all()
				.collectList();
	}
}
