package com.harvester.socialmediaharvester.model;

/**
 * Where an alert is: Open until an Operator or Admin acknowledges it, and Closed, acknowledged or not, once its
 * problem clears.
 */
public enum AlertState {
	OPEN, ACKNOWLEDGED, CLOSED
}
