package com.harvester.socialmediaharvester.controller;

import java.util.Locale;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.server.ServerWebExchange;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.ISpringWebFluxTemplateEngine;

import reactor.core.publisher.Mono;

/**
 * The email and password form posted to {@code /login}, from {@code templates/sign-in.html}.
 * Rendered here rather than through view resolution, which would answer a JSON-only request with 406.
 */
@Controller
public class SignInController {

	private static final String TEMPLATE = "sign-in";

	private final ISpringWebFluxTemplateEngine templates;

	public SignInController(ISpringWebFluxTemplateEngine templates) {
		this.templates = templates;
	}

	@GetMapping("/login")
	Mono<ResponseEntity<String>> signInPage(ServerWebExchange exchange) {
		Mono<CsrfToken> token = exchange.getAttributeOrDefault(CsrfToken.class.getName(), Mono.empty());
		Outcome outcome = Outcome.of(exchange.getRequest().getQueryParams());
		return token.map(csrf -> page(csrf, outcome))
				.switchIfEmpty(Mono.fromSupplier(() -> page(null, outcome)))
				.map(body -> ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(body));
	}

	private String page(CsrfToken csrf, Outcome outcome) {
		Context context = new Context(Locale.ENGLISH);
		context.setVariable("csrf", csrf);
		context.setVariable("outcome", outcome);
		return templates.process(TEMPLATE, context);
	}

	/** What brought the person to the form; the template shows the matching message. */
	enum Outcome {
		NONE, FAILED, SIGNED_OUT;

		static Outcome of(MultiValueMap<String, String> query) {
			if (query.containsKey("error")) {
				return FAILED;
			}
			return query.containsKey("logout") ? SIGNED_OUT : NONE;
		}
	}
}
