package com.harvester.socialmediaharvester.exception;

import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;

import reactor.core.publisher.Mono;

/**
 * Answers API errors no controller or advice handled (unknown path, unsupported method) via {@link ApiProblems}.
 * Ordered before Spring Boot's default handler, which would answer with its own JSON; pages stay with that one.
 */
@Component
@Order(-2)
public class ApiErrorWebExceptionHandler implements WebExceptionHandler {

	private final ApiProblems problems;

	public ApiErrorWebExceptionHandler(ApiProblems problems) {
		this.problems = problems;
	}

	@Override
	public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
		if (exchange.getResponse().isCommitted() || !problems.isApiRequest(exchange)) {
			return Mono.error(failure);
		}
		return problems.writeFailure(exchange, failure);
	}
}
