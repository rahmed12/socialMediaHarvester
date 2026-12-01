package com.harvester.socialmediaharvester.security;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.web.server.ServerWebExchange;

import com.harvester.socialmediaharvester.exception.ApiProblems;

import reactor.core.publisher.Mono;

/**
 * Answers an API request made without signing in with {@link ApiProblems#signInRequired}.
 * The security filter chain runs before any controller, so the REST exception handler
 * never sees this failure.
 */
public class ProblemDetailAuthenticationEntryPoint implements ServerAuthenticationEntryPoint {

	private final ApiProblems problems;

	public ProblemDetailAuthenticationEntryPoint(ApiProblems problems) {
		this.problems = problems;
	}

	@Override
	public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException ex) {
		return problems.writeSignInRequired(exchange);
	}
}
