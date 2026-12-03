package com.harvester.socialmediaharvester.model;

/** The orders a list of Posts can come in; a metric order uses each Post's latest Metric Snapshot. */
public enum PostSort {
	NEWEST, OLDEST, MOST_VIEWS, MOST_LIKES, MOST_COMMENTS
}
