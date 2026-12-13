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
 * Sends a signed-out page request to the fixed {@code /login}, with its path (not its query) as the encoded
 * {@code next}, which the sign-in page follows once signed in only when it is a path of this app.
 */
public class SignInRedirectEntryPoint implements ServerAuthenticationEntryPoint {

	/** The frontend's sign-in page, which form sign-in also posts to. */
	public static final String SIGN_IN_PAGE = "/login";

	private final ServerRedirectStrategy redirect = new DefaultServerRedirectStrategy();

	@Override
	public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException ex) {
		String askedFor = exchange.getRequest().getPath().pathWithinApplication().value();
		URI location = "/".equals(askedFor)
				? URI.create(SIGN_IN_PAGE)
				: URI.create(SIGN_IN_PAGE + "?next=" + URLEncoder.encode(askedFor, StandardCharsets.UTF_8));
		return redirect.sendRedirect(exchange, location);
	}
}
