package com.harvester.socialmediaharvester.security;

import org.springframework.core.io.ClassPathResource;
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

	/** The built frontend, the same file {@code controller.FrontendController} answers every page path with. */
	private static final Resource FRONTEND = new ClassPathResource("static/index.html");

	private static final int BUFFER_SIZE = 4096;

	private final ApiProblems problems;

	public NotAvailableToYourRoleHandler(ApiProblems problems) {
		this.problems = problems;
	}

	@Override
	public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
		if (problems.isApiRequest(exchange)) {
			return problems.writeNotAvailableToYourRole(exchange);
		}
		ServerHttpResponse response = exchange.getResponse();
		response.setStatusCode(HttpStatus.FORBIDDEN);
		response.getHeaders().setContentType(MediaType.TEXT_HTML);
		return response.writeWith(DataBufferUtils.read(FRONTEND, response.bufferFactory(), BUFFER_SIZE)
				.subscribeOn(Schedulers.boundedElastic()));
	}
}
