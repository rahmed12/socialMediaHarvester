package com.harvester.socialmediaharvester.security;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.DefaultServerRedirectStrategy;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.ServerRedirectStrategy;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/**
 * Sends a page asked for without signing in to the frontend's sign-in page, which returns to it once signed in.
 * The redirect always goes to the fixed {@code /login}; the path asked for rides along only as the encoded value of
 * {@code next}, without its query, and the sign-in page follows it only when it is a path of this app.
 */
public class SignInRedirectEntryPoint implements ServerAuthenticationEntryPoint {

	private static final String SIGN_IN = "/login";

	private final ServerRedirectStrategy redirect = new DefaultServerRedirectStrategy();

	@Override
	public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException ex) {
		String askedFor = exchange.getRequest().getPath().pathWithinApplication().value();
		URI location = "/".equals(askedFor)
				? URI.create(SIGN_IN)
				: URI.create(SIGN_IN + "?next=" + URLEncoder.encode(askedFor, StandardCharsets.UTF_8));
		return redirect.sendRedirect(exchange, location);
	}
}
