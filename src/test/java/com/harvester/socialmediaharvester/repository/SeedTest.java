package com.harvester.socialmediaharvester.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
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
import com.harvester.socialmediaharvester.model.TrackingWindows;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

/**
 * db/seed, which only the agent workflows' database gets (.github/actions/agent-database), still fits the migrated
 * tables: applied after the migrations, its Brand, Handle, Posts and Alert read back through the repositories.
 */
@AppTest
class SeedTest {

	/**
	 * The seed keeps its own history: the other test contexts in this JVM share the schema's, and would refuse an
	 * applied migration they cannot find.
	 */
	private static final String SEED_HISTORY = "seed_schema_history";
	/** A second, empty history makes Flyway run the seed again, as it does a changed seed. */
	private static final String SECOND_SEED_HISTORY = "second_seed_schema_history";
	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";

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

	@AfterEach
	void dropSeedHistory() {
		database.sql("DROP TABLE IF EXISTS seed_schema_history, second_seed_schema_history").then().block();
	}

	@Test
	void theSeedFillsTheMigratedTablesTheScreensRead() {
		applySeed(SEED_HISTORY);

		assertThat(brands.findAllNotRemoved().map(Brand::name).collectList().block()).containsExactly("NBA");
		assertThat(handles.findByPlatformKeyAndPlatformAccountId("youtube", NBA_CHANNEL).block())
				.satisfies(handle -> {
					assertThat(handle.name()).isEqualTo("@NBA");
					assertThat(handle.status()).isEqualTo(HandleStatus.ACTIVE);
				});
		assertThat(allPosts())
				.extracting(post -> post.post().title(), post -> post.latestMetrics().views(),
						PostInList::metricSnapshots)
				.containsExactlyInAnyOrder(
						tuple("Top 10 Plays of the Night", 1523004L, 1L),
						tuple("NBA Postgame Show", 88412L, 1L),
						tuple("Every Buzzer Beater This Season So Far", 640200L, 1L));
		assertThat(alerts.findUnclosed().collectList().block())
				.extracting(Alert::kind, Alert::state, Alert::handleName)
				.containsExactly(tuple(AlertKind.FAILED_RUN, AlertState.OPEN, "@NBA"));
	}

	@Test
	void aSeedRunAgainLeavesTheDatabaseItFilledAsItIs() {
		applySeed(SEED_HISTORY);
		applySeed(SECOND_SEED_HISTORY);

		assertThat(brands.findAllNotRemoved().map(Brand::name).collectList().block()).containsExactly("NBA");
		assertThat(allPosts()).hasSize(3);
	}

	private List<PostInList> allPosts() {
		return posts.findAll(new PostFilter(null, null, null, null, null, null, null, null),
				new TrackingWindows(Map.of("youtube", 14), TestClock.START), new ListPage(0, 50))
				.collectList().block();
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
