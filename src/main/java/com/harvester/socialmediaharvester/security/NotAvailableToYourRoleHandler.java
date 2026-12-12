package com.harvester.socialmediaharvester.security;

import org.springframework.core.io.Resource;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.server.ServerWebExchange;

import com.harvester.socialmediaharvester.exception.ApiProblems;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Answers a role that may not open what it asked for: the API with {@link ApiProblems#notAvailableToYourRole}, a
 * page with 403 and the frontend, which says the page is not available to the role.
 */
public class NotAvailableToYourRoleHandler implements ServerAccessDeniedHandler {

	private static final int BUFFER_SIZE = 4096;

	private final ApiProblems problems;

	/** The built frontend, the same file every page path answers with. */
	private final Resource frontendIndex;

	public NotAvailableToYourRoleHandler(ApiProblems problems, Resource frontendIndex) {
		this.problems = problems;
		this.frontendIndex = frontendIndex;
	}

	@Override
	public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
		if (problems.isApiRequest(exchange)) {
			return problems.writeNotAvailableToYourRole(exchange);
		}
		ServerHttpResponse response = exchange.getResponse();
		response.setStatusCode(HttpStatus.FORBIDDEN);
		response.getHeaders().setContentType(MediaType.TEXT_HTML);
		return response.writeWith(DataBufferUtils.read(frontendIndex, response.bufferFactory(), BUFFER_SIZE)
				.subscribeOn(Schedulers.boundedElastic()));
	}
}
