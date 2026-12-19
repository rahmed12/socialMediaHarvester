package com.harvester.socialmediaharvester.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/** A published range whose start is after its end can contain no Post; both ends are whole days, both included. */
class PostFilterTest {

	private static final LocalDate DECEMBER_1 = LocalDate.parse("2025-12-01");
	private static final LocalDate DECEMBER_31 = LocalDate.parse("2025-12-31");

	@Test
	void aPublishedRangeIsReversedOnlyWhenItStartsAfterItEnds() {
		assertThat(publishedRange(DECEMBER_31, DECEMBER_1).publishedRangeReversed()).isTrue();
		assertThat(publishedRange(DECEMBER_1, DECEMBER_31).publishedRangeReversed()).isFalse();
		assertThat(publishedRange(DECEMBER_1, DECEMBER_1).publishedRangeReversed()).isFalse();
	}

	@Test
	void aPublishedRangeWithOneEndOrNoneIsNotReversed() {
		assertThat(publishedRange(DECEMBER_31, null).publishedRangeReversed()).isFalse();
		assertThat(publishedRange(null, DECEMBER_1).publishedRangeReversed()).isFalse();
		assertThat(publishedRange(null, null).publishedRangeReversed()).isFalse();
	}

	private static PostFilter publishedRange(LocalDate from, LocalDate to) {
		return new PostFilter(null, null, null, null, null, from, to, null);
	}
}
