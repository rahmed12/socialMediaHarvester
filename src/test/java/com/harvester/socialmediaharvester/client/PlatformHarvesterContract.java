package com.harvester.socialmediaharvester.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.model.CallCost;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shared Harvester contract (spec #27, seam 2): every Platform's Harvester and Handle lookup, run against
 * its recorded responses with a fake Rate Limit counter. A Platform's test extends this class and queues its own
 * recordings; TikTok and X will pass the same checks.
 */
public abstract class PlatformHarvesterContract {

	/** The time the Harvester runs at; a Platform's recordings are placed around it. */
	protected static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

	protected final PlatformApiStub platformApi = new PlatformApiStub();

	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * One Handle whose Posts reach past the Tracking Window, as its recordings describe it.
	 *
	 * @param request what to ask the Harvester for
	 * @param postIdsInWindow the Platform post ids published inside the Tracking Window
	 * @param calls how many API calls the whole Harvest takes
	 */
	public record Scenario(HarvestRequest request, Set<String> postIdsInWindow, int calls) {
	}

	/** The Platform under test, calling {@link #platformApi} and reading the time from {@code clock}. */
	protected abstract Platform platform(Clock clock);

	/** Queues, in call order, every recorded response the Harvest in the returned scenario needs. */
	protected abstract Scenario queueAHandleWhosePostsReachPastTheTrackingWindow();

	/**
	 * Queues, in call order, every recorded response the Harvest of an Authorized Handle needs: the same Handle and
	 * Tracking Window, read with the owner's token in {@link HarvestRequest#ownerToken()}, Private Data included.
	 * {@code null} (the default) for a Platform with no Platform Login, whose Handles are never Authorized: the
	 * Authorized Handle tests are then skipped.
	 */
	protected Scenario queueAnAuthorizedHandleWhosePostsReachPastTheTrackingWindow() {
		return null;
	}

	/**
	 * Queues the responses for an Authorized Handle whose owner's token the Platform rejects on the first call, then
	 * the Public Data the Harvest carries on with through the System Credential. {@code null} (the default) for a
	 * Platform with no Platform Login.
	 */
	protected Scenario queueAnAuthorizedHandleWhoseOwnerTokenIsRejected() {
		return null;
	}

	/**
	 * Queues, in call order, a Harvest of the same Handle in which the Platform explicitly says one Tracked Post is
	 * gone, and returns the scenario, whose request names that Post among its Tracked Posts, and the gone Post's id.
	 */
	protected abstract GoneScenario queueAHandleWithATrackedPostThePlatformSaysIsGone();

	/** A Harvest in which the Platform says the Tracked Post {@code gonePostId} no longer exists. */
	public record GoneScenario(Scenario scenario, String gonePostId) {
	}

	/** Queues the answer for a Handle name the Platform knows and returns that name and its account id. */
	protected abstract List<String> queueAKnownHandleName();

	/** Queues the answer for a Handle name the Platform doesn't know and returns that name. */
	protected abstract String queueAnUnknownHandleName();

	@AfterEach
	void stopStub() {
		platformApi.close();
	}

	@Test
	void collectsEveryPostInTheTrackingWindowAndPagesNoFurther() {
		Scenario scenario = queueAHandleWhosePostsReachPastTheTrackingWindow();

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.unlimited());

		assertThat(harvest.posts()).extracting(HarvestedPayload::platformPostId)
				.containsExactlyInAnyOrderElementsOf(scenario.postIdsInWindow());
		assertThat(harvest.stoppedAtRateLimit()).isFalse();
		assertThat(platformApi.requestsReceived()).isEqualTo(scenario.calls());
	}

	@Test
	void bringsBackTheHandlesAccountPayload() {
		Scenario scenario = queueAHandleWhosePostsReachPastTheTrackingWindow();

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.unlimited());

		assertThat(harvest.account()).isNotNull();
		assertThat(harvest.account().platformPostId()).isNull();
	}

	@Test
	void aPlainHandlesPayloadsArePublicDataFetchedWithoutAnOwnersToken() {
		Scenario scenario = queueAHandleWhosePostsReachPastTheTrackingWindow();

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.unlimited());

		List<HarvestedPayload> payloads = harvest.allPayloads();
		assertThat(payloads).isNotEmpty().allSatisfy(payload -> {
			assertThat(payload.label()).isEqualTo(DataLabel.PUBLIC);
			assertThat(payload.fetchedWithOwnerToken()).isFalse();
			assertThat(payload.fetchedAt()).isEqualTo(NOW);
			assertThat(payload.endpoint()).isNotBlank();
			assertThat(payload.apiVersion()).isNotBlank();
			assertThat(json.readTree(payload.content()).isObject()).as("the content is one JSON object").isTrue();
		});
	}

	@Test
	void anAuthorizedHarvestReadsPublicDataWithTheOwnersTokenAndLabelsItsPrivateDataPrivate() {
		Scenario scenario = queueAnAuthorizedHandleWhosePostsReachPastTheTrackingWindow();
		assumeTrue(scenario != null, "the Platform has no Authorized Handles");

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.unlimited());

		assertThat(harvest.allPayloads()).allSatisfy(payload -> {
			assertThat(payload.fetchedWithOwnerToken()).as("fetched with the owner's token").isTrue();
			assertThat(json.readTree(payload.content()).isObject()).as("the content is one JSON object").isTrue();
		});
		assertThat(harvest.account().label()).isEqualTo(DataLabel.PUBLIC);
		assertThat(postIdsLabelled(harvest, DataLabel.PUBLIC))
				.containsExactlyInAnyOrderElementsOf(scenario.postIdsInWindow());
		assertThat(postIdsLabelled(harvest, DataLabel.PRIVATE)).isNotEmpty()
				.isSubsetOf(scenario.postIdsInWindow());
		assertThat(harvest.ownerTokenRejected()).isFalse();
		assertThat(platformApi.requestsReceived()).isEqualTo(scenario.calls());
	}

	@Test
	void anAuthorizedHarvestChargesEveryCallPrivateOnesToo() {
		Scenario scenario = queueAnAuthorizedHandleWhosePostsReachPastTheTrackingWindow();
		assumeTrue(scenario != null, "the Platform has no Authorized Handles");
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		Harvest harvest = harvest(scenario, rateLimit);

		assertThat(harvest.calls()).hasSize(scenario.calls());
		assertThat(harvest.calls()).extracting(CallCost::units).containsExactlyElementsOf(rateLimit.charged());
	}

	@Test
	void aRejectedOwnerTokenIsReportedAndTheHarvestCarriesOnWithPublicDataOnly() {
		Scenario scenario = queueAnAuthorizedHandleWhoseOwnerTokenIsRejected();
		assumeTrue(scenario != null, "the Platform has no Authorized Handles");

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.unlimited());

		assertThat(harvest.ownerTokenRejected()).isTrue();
		assertThat(harvest.stoppedAtRateLimit()).isFalse();
		assertThat(harvest.account()).isNotNull();
		assertThat(harvest.allPayloads()).allSatisfy(payload -> {
			assertThat(payload.label()).isEqualTo(DataLabel.PUBLIC);
			assertThat(payload.fetchedWithOwnerToken()).isFalse();
		});
		assertThat(harvest.posts()).extracting(HarvestedPayload::platformPostId)
				.containsExactlyInAnyOrderElementsOf(scenario.postIdsInWindow());
		assertThat(platformApi.requestsReceived()).isEqualTo(scenario.calls());
	}

	@Test
	void reportsAndChargesTheCostOfEveryCall() {
		Scenario scenario = queueAHandleWhosePostsReachPastTheTrackingWindow();
		FakeRateLimitCounter rateLimit = FakeRateLimitCounter.unlimited();

		Harvest harvest = harvest(scenario, rateLimit);

		assertThat(harvest.calls()).hasSize(scenario.calls()).allSatisfy(call -> {
			assertThat(call.endpoint()).isNotBlank();
			assertThat(call.units()).isPositive();
		});
		assertThat(harvest.calls()).extracting(CallCost::units).containsExactlyElementsOf(rateLimit.charged());
	}

	@Test
	void stopsEarlyWithAPartialHarvestWhenTheRateLimitRefuses() {
		Scenario scenario = queueAHandleWhosePostsReachPastTheTrackingWindow();
		int callsAllowed = scenario.calls() - 1;

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.allowing(callsAllowed));

		assertThat(harvest.stoppedAtRateLimit()).isTrue();
		assertThat(harvest.calls()).hasSize(callsAllowed);
		assertThat(platformApi.requestsReceived()).isEqualTo(callsAllowed);
	}

	@Test
	void reportsATrackedPostAsGoneWhenThePlatformSaysItNoLongerExists() {
		GoneScenario gone = queueAHandleWithATrackedPostThePlatformSaysIsGone();

		Harvest harvest = harvest(gone.scenario(), FakeRateLimitCounter.unlimited());

		assertThat(harvest.gone()).containsExactly(gone.gonePostId());
		assertThat(harvest.posts()).extracting(HarvestedPayload::platformPostId).doesNotContain(gone.gonePostId());
	}

	@Test
	void reportsNoPostAsGoneWhenAllAreReturned() {
		Scenario scenario = withEveryPostInWindowTracked(queueAHandleWhosePostsReachPastTheTrackingWindow());

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.unlimited());

		assertThat(harvest.gone()).isEmpty();
	}

	@Test
	void reportsNoPostAsGoneWhenTheRateLimitStoppedItBeforeReadingThem() {
		Scenario scenario = withEveryPostInWindowTracked(queueAHandleWhosePostsReachPastTheTrackingWindow());

		Harvest harvest = harvest(scenario, FakeRateLimitCounter.allowing(scenario.calls() - 1));

		assertThat(harvest.stoppedAtRateLimit()).isTrue();
		assertThat(harvest.gone()).isEmpty();
	}

	@Test
	void looksUpAKnownHandleNameAsItsAccountId() {
		List<String> nameAndAccountId = queueAKnownHandleName();

		StepVerifier.create(platform(fixedClock()).lookUpAccountId(nameAndAccountId.get(0),
				FakeRateLimitCounter.unlimited()))
				.expectNext(nameAndAccountId.get(1))
				.verifyComplete();
	}

	@Test
	void looksUpAnUnknownHandleNameAsNothing() {
		String name = queueAnUnknownHandleName();

		StepVerifier.create(platform(fixedClock()).lookUpAccountId(name, FakeRateLimitCounter.unlimited()))
				.verifyComplete();
	}

	private static List<String> postIdsLabelled(Harvest harvest, DataLabel label) {
		return harvest.posts().stream()
				.filter(payload -> payload.label() == label)
				.map(HarvestedPayload::platformPostId)
				.toList();
	}

	private Harvest harvest(Scenario scenario, FakeRateLimitCounter rateLimit) {
		AtomicReference<Harvest> harvest = new AtomicReference<>();
		StepVerifier.create(platform(fixedClock()).harvester().harvest(scenario.request(), rateLimit))
				.consumeNextWith(harvest::set)
				.verifyComplete();
		return harvest.get();
	}

	private static Scenario withEveryPostInWindowTracked(Scenario scenario) {
		HarvestRequest request = scenario.request();
		return new Scenario(new HarvestRequest(request.platformAccountId(), request.trackingWindowStart(),
				List.copyOf(scenario.postIdsInWindow()), request.handleName(), request.ownerToken()),
				scenario.postIdsInWindow(), scenario.calls());
	}

	private static Clock fixedClock() {
		return Clock.fixed(NOW, ZoneOffset.UTC);
	}
}
