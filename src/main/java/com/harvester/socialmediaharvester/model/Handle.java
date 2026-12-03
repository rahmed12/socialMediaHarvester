package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * One account on one Platform, in exactly one Brand. {@code platformKey} names the Platform plug-in;
 * {@code platformAccountId} is the Platform's own id, which stays when the account's name changes.
 */
@Table("handle")
public record Handle(@Id Long id, long brandId, String platformKey, String platformAccountId, String name,
		HandleStatus status, Instant createdAt) {

	public Handle withName(String newName) {
		return new Handle(id, brandId, platformKey, platformAccountId, newName, status, createdAt);
	}

	public Handle removed() {
		return new Handle(id, brandId, platformKey, platformAccountId, name, HandleStatus.REMOVED, createdAt);
	}

	/** A removed Handle added again: back in collection, under the Brand and with the name given now. */
	public Handle addedAgain(long newBrandId, String newName) {
		return new Handle(id, newBrandId, platformKey, platformAccountId, newName, HandleStatus.ACTIVE, createdAt);
	}

	/** A Stopped Handle: its Platform reported a lasting problem with it. */
	public Handle stopped() {
		return new Handle(id, brandId, platformKey, platformAccountId, name, HandleStatus.STOPPED, createdAt);
	}

	/** A Stopped Handle an Operator or Admin put back into collection. */
	public Handle restarted() {
		return new Handle(id, brandId, platformKey, platformAccountId, name, HandleStatus.ACTIVE, createdAt);
	}

	public boolean isStopped() {
		return status == HandleStatus.STOPPED;
	}

	public boolean isRemoved() {
		return status == HandleStatus.REMOVED;
	}
}
