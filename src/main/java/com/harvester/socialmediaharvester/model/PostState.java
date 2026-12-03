package com.harvester.socialmediaharvester.model;

/**
 * Where a Post stands (GLOSSARY.md): a Tracked Post is inside its Handle's Tracking Window and gets a Metric Snapshot
 * each run, a Frozen Post is older and keeps its history, and an Unavailable Post is one its Platform says is gone.
 */
public enum PostState {
	TRACKED, FROZEN, UNAVAILABLE
}
