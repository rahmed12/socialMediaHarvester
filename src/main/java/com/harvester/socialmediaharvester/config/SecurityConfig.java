package com.harvester.socialmediaharvester.config;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.web.server.DelegatingServerAuthenticationEntryPoint;
import org.springframework.security.web.server.DelegatingServerAuthenticationEntryPoint.DelegateEntry;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.RedirectServerAuthenticationEntryPoint;
import org.springframework.security.web.server.csrf.CsrfWebFilter;
import org.springframework.security.web.server.util.matcher.AndServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.NegatedServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.thymeleaf.spring6.ISpringWebFluxTemplateEngine;

import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.security.NotAvailableToYourRoleHandler;
import com.harvester.socialmediaharvester.security.ProblemDetailAuthenticationEntryPoint;
import com.harvester.socialmediaharvester.security.SignedInAccountRefreshFilter;

/**
 * Form sign-in on {@link ServerHttpSecurity} (ADR 0010), and every role check: the server enforces them whatever
 * the UI shows. Only the sign-in page, the built React assets, Actuator {@code health} (with its probe groups), the
 * Connect pages, Meta's signed callbacks and a Data Deletion Request's status page are reachable without signing
 * in. Pages redirect to the sign-in form; the API answers 401 with a {@code ProblemDetail}. A role that may not
 * open something gets "Not available to your role" (403).
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class SecurityConfig {

	private static final String ADMIN = Role.ADMIN.name();
	private static final String OPERATOR = Role.OPERATOR.name();
	private static final String VIEWER = Role.VIEWER.name();
	private static final String META_CALLBACKS = "/api/meta/*";

	@Bean
	SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ApiProblems problems,
			ReactiveUserDetailsService users, ISpringWebFluxTemplateEngine templates) {
		DelegateEntry apiRefused = new DelegateEntry(problems.apiRequests(),
				new ProblemDetailAuthenticationEntryPoint(problems));
		DelegatingServerAuthenticationEntryPoint entryPoint =
				new DelegatingServerAuthenticationEntryPoint(List.of(apiRefused));
		entryPoint.setDefaultEntryPoint(new RedirectServerAuthenticationEntryPoint("/login"));

		return http
				.authorizeExchange(exchanges -> exchanges
						.pathMatchers("/login", "/assets/**", "/favicon.ico", "/actuator/health", "/actuator/health/**")
								.permitAll()
						// Account owners are not users of the app: a usable Connect Link is their only access.
						.pathMatchers("/connect/**").permitAll()
						// Meta's callbacks (#50) prove themselves with Meta's signed request; a deletion's status
						// page is found by its confirmation code.
						.pathMatchers(HttpMethod.POST, META_CALLBACKS).permitAll()
						.pathMatchers(HttpMethod.GET, "/data-deletion/*").permitAll()
						.pathMatchers("/actuator", "/actuator/**").hasRole(ADMIN)
						.pathMatchers(HttpMethod.GET, "/api/me", "/api/csrf").authenticated()
						.pathMatchers("/api/brands/*/connect-links").hasRole(ADMIN)
						// Raw Payload content is for Admins only (#33).
						.pathMatchers("/api/posts/*/raw-payload").hasRole(ADMIN)
						.pathMatchers(HttpMethod.GET, "/api/brands", "/api/brands/**", "/api/handles",
								"/api/handles/**", "/api/posts", "/api/posts/*", "/api/platforms").hasRole(VIEWER)
						.pathMatchers(HttpMethod.POST, "/api/manual-runs", "/api/handles/*/restart").hasRole(OPERATOR)
						.pathMatchers(HttpMethod.GET, "/api/rate-limits", "/api/rate-limits/flags",
								"/api/manual-runs/estimate", "/api/collection-runs").hasRole(OPERATOR)
						// Viewers don't see alerts (#43).
						.pathMatchers("/api/alerts", "/api/alerts/**", "/alerts").hasRole(OPERATOR)
						.pathMatchers("/api/users", "/api/users/**", "/users", "/deletion-log", "/authorizations")
								.hasRole(ADMIN)
						// An API endpoint without a rule above is Admin-only until it is given one.
						.pathMatchers("/api/**").hasRole(ADMIN)
						.anyExchange().authenticated())
				// Meta posts its callbacks server to server, without our CSRF token; the signature replaces it.
				.csrf(csrf -> csrf.requireCsrfProtectionMatcher(new AndServerWebExchangeMatcher(
						CsrfWebFilter.DEFAULT_CSRF_MATCHER,
						new NegatedServerWebExchangeMatcher(ServerWebExchangeMatchers.pathMatchers(META_CALLBACKS)))))
				.formLogin(form -> form.loginPage("/login"))
				.addFilterBefore(new SignedInAccountRefreshFilter(users), SecurityWebFiltersOrder.AUTHORIZATION)
				.exceptionHandling(handling -> handling
						.authenticationEntryPoint(entryPoint)
						.accessDeniedHandler(new NotAvailableToYourRoleHandler(problems, templates)))
				.build();
	}
}
