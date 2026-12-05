package com.harvester.socialmediaharvester.security;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.server.ServerWebExchange;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.ISpringWebFluxTemplateEngine;

import com.harvester.socialmediaharvester.exception.ApiProblems;

import reactor.core.publisher.Mono;

/**
 * Answers a signed-in person whose role may not open what they asked for: the API with
 * {@link ApiProblems#notAvailableToYourRole}, a page with the plain {@code templates/not-available.html}.
 */
public class NotAvailableToYourRoleHandler implements ServerAccessDeniedHandler {

	private static final String TEMPLATE = "not-available";

	private final ApiProblems problems;
	private final ISpringWebFluxTemplateEngine templates;

	public NotAvailableToYourRoleHandler(ApiProblems problems, ISpringWebFluxTemplateEngine templates) {
		this.problems = problems;
		this.templates = templates;
	}

	@Override
	public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
		if (problems.isApiRequest(exchange)) {
			return problems.writeNotAvailableToYourRole(exchange);
		}
		ServerHttpResponse response = exchange.getResponse();
		response.setStatusCode(HttpStatus.FORBIDDEN);
		response.getHeaders().setContentType(MediaType.TEXT_HTML);
		return Mono.fromSupplier(() -> page(response))
				.flatMap(body -> response.writeWith(Mono.just(body)));
	}

	private DataBuffer page(ServerHttpResponse response) {
		Context context = new Context(Locale.ENGLISH);
		context.setVariable("message", ApiProblems.NOT_AVAILABLE_TO_YOUR_ROLE);
		byte[] html = templates.process(TEMPLATE, context).getBytes(StandardCharsets.UTF_8);
		return response.bufferFactory().wrap(html);
	}
}
