package com.harvester.socialmediaharvester.model;

/** Where a Collection Run is; it ends Completed, Partial (stopped at the Rate Limit) or Failed (GLOSSARY.md). */
public enum CollectionRunStatus {
	QUEUED, RUNNING, COMPLETED, PARTIAL, FAILED
}
