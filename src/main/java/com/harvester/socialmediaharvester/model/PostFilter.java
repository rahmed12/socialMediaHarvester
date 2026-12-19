package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Which Posts a list shows and in what order; a {@code null} filter lets every Post through. Published dates are
 * whole days in UTC, both ends included. There is no free-text search.
 */
public record PostFilter(Long handleId, Long brandId, String platformKey, PostType postType, PostState state,
		LocalDate publishedFrom, LocalDate publishedTo, PostSort sort) {

	/** The first instant a Post may be published at, or {@code null}. */
	public Instant publishedSince() {
		return publishedFrom == null ? null : publishedFrom.atStartOfDay(ZoneOffset.UTC).toInstant();
	}

	/** The instant a Post must be published before, or {@code null}. */
	public Instant publishedBefore() {
		return publishedTo == null ? null : publishedTo.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
	}

	/** Whether both published ends are given and the first is after the last, so no Post could be in the range. */
	public boolean publishedRangeReversed() {
		return publishedFrom != null && publishedTo != null && publishedFrom.isAfter(publishedTo);
	}

	public PostSort sortOrDefault() {
		return sort == null ? PostSort.NEWEST : sort;
	}

	public PostFilter ofHandle(long handle) {
		return new PostFilter(handle, brandId, platformKey, postType, state, publishedFrom, publishedTo, sort);
	}
}
