package com.harvester.socialmediaharvester.controller;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import reactor.core.publisher.Mono;

/**
 * Any page path, known or not, answers with the built {@code index.html}; the frontend shows that page or its
 * "not found" screen, and {@code /login} is its sign-in page. SecurityConfig decides which roles may open each one.
 */
@Controller
public class FrontendController {

	private static final Resource INDEX = new ClassPathResource("static/index.html");

	/** First path segments the frontend never answers: API, Actuator, assets and the server-rendered pages. */
	private static final String NOT_FRONTEND = "api|actuator|assets|favicon\\.ico|logout|connect|data-deletion";

	@GetMapping("/{section:(?!(?:" + NOT_FRONTEND + ")$).+}/**")
	Mono<ResponseEntity<Resource>> page() {
		return Mono.just(ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(INDEX));
	}
}
