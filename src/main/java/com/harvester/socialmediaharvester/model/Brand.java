package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/** A real-world organization or person whose Handles are grouped together. A removed Brand keeps its row. */
@Table("brand")
public record Brand(@Id Long id, String name, Instant createdAt, Instant removedAt) {

	public Brand withName(String newName) {
		return new Brand(id, newName, createdAt, removedAt);
	}

	public Brand removedAt(Instant when) {
		return new Brand(id, name, createdAt, when);
	}
}
