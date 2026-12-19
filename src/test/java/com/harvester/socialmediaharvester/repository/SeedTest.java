package com.harvester.socialmediaharvester.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;

import com.harvester.socialmediaharvester.model.Alert;
import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertState;
import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.model.ListPage;
import com.harvester.socialmediaharvester.model.PostFilter;
import com.harvester.socialmediaharvester.model.PostInList;
import com.harvester.socialmediaharvester.model.PostState;
import com.harvester.socialmediaharvester.model.TrackingWindows;
import com.harvester.socialmediaharvester.support.AppTest;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * db/seed, which only the agent workflows' database gets (.github/actions/agent-database), still fits the migrated
 * tables: applied after the migrations, its Brand, Handle, Posts and Alert read back through the repositories.
 */
@AppTest
class SeedTest {

	/**
	 * The seed keeps its own history: the other test contexts in this JVM share the schema's, and would refuse an
	 * applied migration they cannot find. HarnessReset empties it with the other tables before each test.
	 */
	private static final String SEED_HISTORY = "seed_schema_history";
	/** A second, empty history makes Flyway run the seed again, as it does a changed seed. */
	private static final String SECOND_SEED_HISTORY = "second_seed_schema_history";
	private static final String NBA_PLATFORM_ACCOUNT_ID = "UCWJ2lWNubArHWmf3FIHbfcQ";

	@Autowired
	Flyway flyway;

	@Autowired
	BrandRepository brands;

	@Autowired
	HandleRepository handles;

	@Autowired
	PostListRepository posts;

	@Autowired
	AlertRepository alerts;

	@Autowired
	DatabaseClient database;

	@Test
	void theSeedFillsTheMigratedTablesTheScreensRead() {
		applySeed(SEED_HISTORY);

		StepVerifier.create(brands.findAllNotRemoved().map(Brand::name)).expectNext("NBA").verifyComplete();
		StepVerifier.create(handles.findByPlatformKeyAndPlatformAccountId("youtube", NBA_PLATFORM_ACCOUNT_ID))
				.assertNext(handle -> {
					assertThat(handle.name()).isEqualTo("@NBA");
					assertThat(handle.status()).isEqualTo(HandleStatus.ACTIVE);
				})
				.verifyComplete();
		StepVerifier.create(allPosts())
				.assertNext(seeded -> assertThat(seeded)
						.extracting(post -> post.post().title(), PostInList::state,
								post -> post.latestMetrics().views(), PostInList::metricSnapshots)
						.containsExactlyInAnyOrder(
								tuple("Top 10 Plays of the Night", PostState.TRACKED, 1523004L, 1L),
								tuple("NBA Postgame Show", PostState.TRACKED, 88412L, 1L),
								tuple("Every Buzzer Beater This Season So Far", PostState.TRACKED, 640200L, 1L)))
				.verifyComplete();
		StepVerifier.create(alerts.findUnclosed())
				.assertNext(alert -> assertThat(alert)
						.extracting(Alert::kind, Alert::state, Alert::handleName)
						.containsExactly(AlertKind.FAILED_RUN, AlertState.OPEN, "@NBA"))
				.verifyComplete();
	}

	@Test
	void aSeedRunAgainLeavesTheDatabaseItFilledAsItIs() {
		applySeed(SEED_HISTORY);
		applySeed(SECOND_SEED_HISTORY);

		StepVerifier.create(brands.findAllNotRemoved().map(Brand::name)).expectNext("NBA").verifyComplete();
		StepVerifier.create(allPosts()).assertNext(seeded -> assertThat(seeded).hasSize(3)).verifyComplete();
	}

	/** As of the database's now(), which the seed's times follow, not the test clock. */
	private Mono<List<PostInList>> allPosts() {
		return databaseNow()
				.flatMapMany(now -> posts.findAll(new PostFilter(null, null, null, null, null, null, null, null),
						new TrackingWindows(Map.of("youtube", 14), now), new ListPage(0, 50)))
				.collectList();
	}

	private Mono<Instant> databaseNow() {
		return database.sql("SELECT now() AS now").map(row -> row.get("now", Instant.class)).one();
	}

	private void applySeed(String history) {
		Flyway.configure()
				.configuration(flyway.getConfiguration())
				.locations("classpath:db/seed")
				.table(history)
				.baselineOnMigrate(true)
				.load()
				.migrate();
	}
}
