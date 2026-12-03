package com.harvester.socialmediaharvester.model;

/** Whether a Handle is collected: a Stopped Handle waits for someone to act; a removed one is hidden for good. */
public enum HandleStatus {
	ACTIVE, STOPPED, REMOVED
}
