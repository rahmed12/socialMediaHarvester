package com.harvester.socialmediaharvester.controller;

import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import com.harvester.socialmediaharvester.dto.CsrfTokenResponse;

import reactor.core.publisher.Mono;

/** {@code /api/csrf}: the session's CSRF token, which the React app sends with every POST, PUT and DELETE. */
@RestController
public class CsrfController {

	@GetMapping("/api/csrf")
	Mono<CsrfTokenResponse> csrfToken(ServerWebExchange exchange) {
		Mono<CsrfToken> token = exchange.getAttributeOrDefault(CsrfToken.class.getName(), Mono.empty());
		return token.map(csrf -> new CsrfTokenResponse(csrf.getHeaderName(), csrf.getToken()));
	}
}
