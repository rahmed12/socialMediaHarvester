package com.harvester.socialmediaharvester.model;

/** How one daily purge went. A Missed purge is a due time that passed with no purge, such as while the app was down. */
public enum PurgeRunStatus {
	RUNNING, SUCCEEDED, FAILED, MISSED
}
