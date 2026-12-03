package com.harvester.socialmediaharvester.security;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.WebSession;

import reactor.core.publisher.Mono;

/**
 * Checks the signed-in account on every request, so an Admin's change applies to sessions already open: a new role
 * takes effect at once, and an account that was disabled or has gone ends its session and must sign in again.
 */
public class SignedInAccountRefreshFilter implements WebFilter {

	private final ReactiveUserDetailsService users;

	public SignedInAccountRefreshFilter(ReactiveUserDetailsService users) {
		this.users = users;
	}

	@Override
	public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
		return ReactiveSecurityContextHolder.getContext()
				.map(SecurityContext::getAuthentication)
				.filter(UsernamePasswordAuthenticationToken.class::isInstance)
				.flatMap(signedIn -> users.findByUsername(signedIn.getName())
						.map(current -> chain.filter(exchange)
								.contextWrite(ReactiveSecurityContextHolder.withAuthentication(refreshed(current))))
						.switchIfEmpty(Mono.fromSupplier(() -> signOut(exchange, chain))))
				.switchIfEmpty(Mono.fromSupplier(() -> chain.filter(exchange)))
				.flatMap(next -> next);
	}

	private static Authentication refreshed(UserDetails current) {
		return UsernamePasswordAuthenticationToken.authenticated(current, null, current.getAuthorities());
	}

	private static Mono<Void> signOut(ServerWebExchange exchange, WebFilterChain chain) {
		return exchange.getSession()
				.flatMap(WebSession::invalidate)
				.then(chain.filter(exchange).contextWrite(ReactiveSecurityContextHolder.clearContext()));
	}
}
