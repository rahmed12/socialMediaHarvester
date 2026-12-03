package com.harvester.socialmediaharvester.model;

/** One page of a list: {@code number} counts from 0. */
public record ListPage(int number, int size) {

	public long offset() {
		return (long) number * size;
	}
}
