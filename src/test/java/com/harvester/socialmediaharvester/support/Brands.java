package com.harvester.socialmediaharvester.support;

import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Adds Brands through the API, as an Admin does. */
public final class Brands {

	private Brands() {
	}

	/** Adds a Brand with this name; gives its id. */
	public static long addBrand(WebTestClient admin, String name) {
		Map<?, ?> brand = admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) brand.get("id")).longValue();
	}
}
