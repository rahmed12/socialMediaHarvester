package com.harvester.socialmediaharvester.controller;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import reactor.core.publisher.Mono;

/**
 * The React app's own pages, opened by a link or a reload: each answers with the built {@code index.html}, and the
 * React app shows the page for the path. SecurityConfig decides which roles may open each one.
 */
@Controller
public class ReactAppController {

	private static final Resource INDEX = new ClassPathResource("static/index.html");

	@GetMapping({ "/users", "/brands", "/brands/{id}", "/handles", "/handles/{id}", "/posts", "/rate-limits",
			"/collection-runs", "/deletion-log", "/alerts", "/authorizations" })
	Mono<ResponseEntity<Resource>> page() {
		return Mono.just(ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(INDEX));
	}
}
