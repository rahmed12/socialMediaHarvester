package com.harvester.socialmediaharvester.exception;

/**
 * A list was asked for a page smaller than one item or larger than the largest page allowed, or for a page before
 * the first.
 */
public class PageSizeOutOfRangeException extends RuntimeException {

	private final int maxPageSize;

	public PageSizeOutOfRangeException(int maxPageSize) {
		super("Page size out of range");
		this.maxPageSize = maxPageSize;
	}

	public int maxPageSize() {
		return maxPageSize;
	}
}
