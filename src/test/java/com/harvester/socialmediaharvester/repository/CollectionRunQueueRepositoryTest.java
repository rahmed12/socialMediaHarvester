package com.harvester.socialmediaharvester.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Claiming runs from the queue in the database: two app instances claiming at the same moment never get the same
 * run, and together stay within the Platform's {@code max-parallel-runs}.
 */
@AppTest
class CollectionRunQueueRepositoryTest {

	private static final Instant NOW = TestClock.START;

	@Autowired
	CollectionRunQueueRepository queue;

	@Autowired
	BrandRepository brands;

	@Autowired
	HandleRepository handles;

	@Autowired
	TransactionalOperator transactions;

	@Autowired
	DatabaseClient database;

	@Test
	void twoInstancesClaimingAtOnceNeverGetTheSameRun() {
		queueRunsOfNewHandles(3);

		StepVerifier.create(claimAtOnce(OptionalInt.empty()))
				.assertNext(claims -> {
					List<Long> claimedIds = new ArrayList<>();
					claims.forEach(claim -> claim.forEach(run -> claimedIds.add(run.id())));
					assertThat(claimedIds).hasSize(3).doesNotHaveDuplicates();
					assertThat(claims.get(0)).allSatisfy(run -> assertThat(run.claimedBy()).isEqualTo("instance-a"));
					assertThat(claims.get(1)).allSatisfy(run -> assertThat(run.claimedBy()).isEqualTo("instance-b"));
				})
				.verifyComplete();
	}

	@Test
	void twoInstancesTogetherStayWithinMaxParallelRuns() {
		queueRunsOfNewHandles(3);

		StepVerifier.create(claimAtOnce(OptionalInt.of(2)))
				.assertNext(claims -> assertThat(claims.get(0).size() + claims.get(1).size()).isEqualTo(2))
				.verifyComplete();
	}

	@Test
	void theMostOverdueRunIsClaimedFirst() {
		List<Long> handleIds = queueRunsOfNewHandles(3);

		StepVerifier.create(transactions.transactional(
				queue.claim("youtube", OptionalInt.of(1), true, true, NOW, "instance-a").collectList()))
				.assertNext(claimed -> assertThat(claimed).extracting(CollectionRun::handleId)
						.containsExactly(handleIds.getLast()))
				.verifyComplete();
	}

	@Test
	void scheduledRunsWaitWhileTheRateLimitHasNoRoomForThem() {
		queueRunsOfNewHandles(NOW.minus(Duration.ofMinutes(1)), NOW);

		StepVerifier.create(transactions.transactional(
				queue.claim("youtube", OptionalInt.empty(), true, false, NOW, "instance-a").collectList()))
				.assertNext(claimed -> assertThat(claimed).isEmpty())
				.verifyComplete();
	}

	@Test
	void aManualRunIsClaimedAheadOfMoreOverdueScheduledRunsEvenWhenTheyMayNotStart() {
		List<Long> handleIds = queueRunsOfNewHandles(3);
		CollectionRun manual = queue.queueManual(handleIds.getFirst(), 30, 14, NOW).block();

		StepVerifier.create(transactions.transactional(
				queue.claim("youtube", OptionalInt.of(1), true, false, NOW, "instance-a").collectList()))
				.assertNext(claimed -> assertThat(claimed).singleElement().satisfies(run -> {
					assertThat(run.id()).isEqualTo(manual.id());
					assertThat(run.kind()).isEqualTo(CollectionRunKind.MANUAL);
					assertThat(run.trackingWindowDays()).isEqualTo(30);
					assertThat(run.overrideDays()).isEqualTo(30);
				}))
				.verifyComplete();
	}

	@Test
	void aHandleWithAManualAndAScheduledRunWaitingHasOnlyOneClaimed() {
		List<Long> handleIds = queueRunsOfNewHandles(1);
		CollectionRun manual = queue.queueManual(handleIds.getFirst(), null, 14, NOW).block();

		StepVerifier.create(transactions.transactional(
				queue.claim("youtube", OptionalInt.empty(), true, true, NOW, "instance-a").collectList()))
				.assertNext(claimed -> assertThat(claimed).extracting(CollectionRun::id).containsExactly(manual.id()))
				.verifyComplete();
	}

	@Test
	void aManualRunQueuedWhileOneIsWaitingKeepsItsPlaceButTakesANewOverride() {
		long handleId = queueRunsOfNewHandles(1).getFirst();
		CollectionRun waiting = queue.queueManual(handleId, 30, 14, NOW).block();

		StepVerifier.create(queue.queueManual(handleId, 60, 14, NOW.plusSeconds(60)))
				.assertNext(run -> {
					assertThat(run.id()).isEqualTo(waiting.id());
					assertThat(run.dueAt()).isEqualTo(NOW);
					assertThat(run.overrideDays()).isEqualTo(60);
					assertThat(run.trackingWindowDays()).isEqualTo(60);
				})
				.verifyComplete();
		StepVerifier.create(queue.queueManual(handleId, null, 14, NOW.plusSeconds(120)))
				.assertNext(run -> {
					assertThat(run.id()).isEqualTo(waiting.id());
					assertThat(run.overrideDays()).isEqualTo(60);
					assertThat(run.trackingWindowDays()).isEqualTo(60);
				})
				.verifyComplete();
	}

	@Test
	void manualRunsWaitWhileTheRateLimitHasNoRoomForThem() {
		List<Long> handleIds = queueRunsOfNewHandles(1);
		queue.queueManual(handleIds.getFirst(), null, 14, NOW).block();

		StepVerifier.create(transactions.transactional(
				queue.claim("youtube", OptionalInt.empty(), false, false, NOW, "instance-a").collectList()))
				.assertNext(claimed -> assertThat(claimed).isEmpty())
				.verifyComplete();
	}

	@Test
	void maxParallelRunsHoldsWhateverPlanPostgresqlPicksForTheClaim() {
		// The run to claim is stored first, so a plan selecting again for each later row would find a second one.
		queueRunsOfNewHandles(NOW.minus(Duration.ofMinutes(1)), NOW);

		StepVerifier.create(transactions.transactional(
				planSelectingTheRunsToClaimOncePerRow()
						.thenMany(queue.claim("youtube", OptionalInt.of(1), true, true, NOW, "instance-a"))
						.collectList()))
				.assertNext(claimed -> assertThat(claimed).hasSize(1))
				.verifyComplete();
	}

	/**
	 * Steers PostgreSQL, until the transaction ends, to a nested-loop semi join that runs a claim's selection of
	 * runs again for each queue row it checks. It picks that plan only once its statistics show a small queue.
	 */
	private Mono<Void> planSelectingTheRunsToClaimOncePerRow() {
		return database.sql("ANALYZE collection_run").then()
				.thenMany(Flux.just("enable_hashagg", "enable_sort", "enable_material", "enable_hashjoin",
						"enable_mergejoin", "enable_indexscan"))
				.concatMap(setting -> database.sql("SET LOCAL " + setting + " = off").then())
				.then();
	}

	/** Instance A holds its claim transaction open while instance B claims too. */
	private Mono<List<List<CollectionRun>>> claimAtOnce(OptionalInt maxRunning) {
		Mono<List<CollectionRun>> a = transactions.transactional(
				queue.claim("youtube", maxRunning, true, true, NOW, "instance-a").collectList()
						.delayUntil(claimed -> Mono.delay(Duration.ofMillis(300))));
		Mono<List<CollectionRun>> b = transactions.transactional(
				queue.claim("youtube", maxRunning, true, true, NOW, "instance-b").collectList())
				.delaySubscription(Duration.ofMillis(100));
		return Mono.zip(a, b).map(both -> List.of(both.getT1(), both.getT2()));
	}

	/** One queued scheduled run per new Handle; each later Handle's run fell due a minute earlier. */
	private List<Long> queueRunsOfNewHandles(int count) {
		return queueRunsOfNewHandles(IntStream.range(0, count)
				.mapToObj(i -> NOW.minus(Duration.ofMinutes(i)))
				.toArray(Instant[]::new));
	}

	/** One queued scheduled run per new Handle, the first due at the first of {@code dueAts}, and so on. */
	private List<Long> queueRunsOfNewHandles(Instant... dueAts) {
		long brand = brands.save(new Brand(null, "NBA", NOW, null)).block().id();
		List<Long> handleIds = new ArrayList<>();
		for (int i = 0; i < dueAts.length; i++) {
			long handle = handles.save(new Handle(null, brand, "youtube", "channel-" + i, "@handle" + i,
					HandleStatus.ACTIVE, NOW, null)).block().id();
			queue.queueScheduled(handle, 14, dueAts[i]).block();
			handleIds.add(handle);
		}
		return handleIds;
	}
}
