package com.harvester.socialmediaharvester.controller;

import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import com.harvester.socialmediaharvester.exception.ApiProblems;

import reactor.core.publisher.Mono;

/**
 * Any page path, known or not, answers with the built {@code index.html}; the frontend shows that page or its
 * "not found" screen. SecurityConfig decides who may open each one; the backend renders no HTML of its own.
 */
@Controller
public class FrontendController {

	/** First path segments the frontend never answers: API, Actuator, assets and sign-out. */
	private static final String NOT_FRONTEND = "api|actuator|assets|favicon\\.ico|" + ApiProblems.SIGN_OUT_SEGMENT;

	private final Resource frontendIndex;

	FrontendController(Resource frontendIndex) {
		this.frontendIndex = frontendIndex;
	}

	@GetMapping("/{section:(?!(?:" + NOT_FRONTEND + ")$).+}/**")
	Mono<ResponseEntity<Resource>> page() {
		return Mono.just(ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(frontendIndex));
	}
}
