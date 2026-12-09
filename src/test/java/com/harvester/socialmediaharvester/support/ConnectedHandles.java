package com.harvester.socialmediaharvester.support;

import java.util.List;
import java.util.Map;

import org.springframework.test.web.reactive.server.WebTestClient;

/** Looks up, through the API as staff see it, the Handles and Authorizations a Connect Link created. */
public final class ConnectedHandles {

	private ConnectedHandles() {
	}

	public static long onlyHandleId(WebTestClient admin) {
		List<?> handles = admin.get().uri("/api/handles").exchange()
				.expectBody(List.class).returnResult().getResponseBody();
		return ((Number) ((Map<?, ?>) handles.getFirst()).get("id")).longValue();
	}

	public static List<Long> authorizationIdsOfHandle(WebTestClient admin, long handle) {
		List<?> authorizations = admin.get().uri("/api/handles/{id}/authorizations", handle).exchange()
				.expectBody(List.class).returnResult().getResponseBody();
		return authorizations.stream().map(item -> ((Number) ((Map<?, ?>) item).get("id")).longValue()).toList();
	}
}
