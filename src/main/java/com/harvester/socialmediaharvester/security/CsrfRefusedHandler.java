package com.harvester.socialmediaharvester.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.HttpStatusServerAccessDeniedHandler;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.server.ServerWebExchange;

import com.harvester.socialmediaharvester.exception.ApiProblems;

import reactor.core.publisher.Mono;

/**
 * The CSRF filter runs before sign-out, so this is sign-out's only refusal: it answers
 * {@link ApiProblems#couldNotSignOut} for the frontend to show. Every other change keeps Spring's plain 403.
 */
public class CsrfRefusedHandler implements ServerAccessDeniedHandler {

	private static final String SIGN_OUT = "/logout";

	private final ApiProblems problems;

	private final ServerAccessDeniedHandler otherwise = new HttpStatusServerAccessDeniedHandler(HttpStatus.FORBIDDEN);

	public CsrfRefusedHandler(ApiProblems problems) {
		this.problems = problems;
	}

	@Override
	public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
		if (SIGN_OUT.equals(exchange.getRequest().getPath().pathWithinApplication().value())) {
			return problems.writeCouldNotSignOut(exchange);
		}
		return otherwise.handle(exchange, denied);
	}
}
