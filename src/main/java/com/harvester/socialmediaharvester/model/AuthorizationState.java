package com.harvester.socialmediaharvester.model;

/** An Authorization is Active while it works and ends Expired, Revoked or Replaced (ADR 0005). */
public enum AuthorizationState {
	ACTIVE, EXPIRED, REVOKED, REPLACED
}
