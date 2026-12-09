package com.harvester.socialmediaharvester.model;

/**
 * Where a run came from: the Collection Schedule, a Manual Run, or a Retention Refresh (stored as a run, GLOSSARY.md).
 * A Retention Refresh is claimed only once no Collection Run waits on its Platform, and stays out of the reserve.
 */
public enum CollectionRunKind {
	SCHEDULED, MANUAL, RETENTION_REFRESH
}
