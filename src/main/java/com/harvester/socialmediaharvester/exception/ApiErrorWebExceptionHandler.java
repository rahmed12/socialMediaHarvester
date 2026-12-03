package com.harvester.socialmediaharvester.exception;

import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;

import reactor.core.publisher.Mono;

/**
 * Answers API errors that never reach a controller, or that no controller advice handled,
 * with a {@link ProblemDetail} from {@link ApiProblems}: an unknown path, an unsupported
 * method or media type, an unexpected failure. Ordered before Spring Boot's default error
 * handler, which would otherwise answer with its own JSON. Page errors are left to that
 * default handling.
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
