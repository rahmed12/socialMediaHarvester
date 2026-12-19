package com.harvester.socialmediaharvester.exception;

import java.time.LocalDate;

/** A list was asked for Posts published from a day after the day they must be published by. */
public class PublishedRangeReversedException extends RuntimeException {

	private final LocalDate publishedFrom;
	private final LocalDate publishedTo;

	public PublishedRangeReversedException(LocalDate publishedFrom, LocalDate publishedTo) {
		super("Published range starts after it ends");
		this.publishedFrom = publishedFrom;
		this.publishedTo = publishedTo;
	}

	public LocalDate publishedFrom() {
		return publishedFrom;
	}

	public LocalDate publishedTo() {
		return publishedTo;
	}
}
