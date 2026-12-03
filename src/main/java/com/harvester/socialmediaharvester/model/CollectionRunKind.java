package com.harvester.socialmediaharvester.model;

/**
 * Whether a run came from the Handle's Collection Schedule, was started by hand (a Manual Run), or is a Retention
 * Refresh. A Retention Refresh is not a Collection Run (GLOSSARY.md), but it is stored as a run of its own kind so its
 * Raw Payloads and Metric Snapshots point at it the same way. It is claimed only once no Collection Run waits on its
 * Platform and, like a scheduled run, stays out of the reserve.
 */
public enum CollectionRunKind {
	SCHEDULED, MANUAL, RETENTION_REFRESH
}
