package com.harvester.socialmediaharvester.config;

import static com.harvester.socialmediaharvester.model.Permission.MANAGE_AUTHORIZATIONS;
import static com.harvester.socialmediaharvester.model.Permission.MANAGE_BRANDS_AND_HANDLES;
import static com.harvester.socialmediaharvester.model.Permission.MANAGE_PURGES;
import static com.harvester.socialmediaharvester.model.Permission.MANAGE_USERS;
import static com.harvester.socialmediaharvester.model.Permission.READ_DATA;
import static com.harvester.socialmediaharvester.model.Permission.SEE_COLLECTION_RUNS;
import static com.harvester.socialmediaharvester.model.Permission.SEE_RATE_LIMITS;
import static com.harvester.socialmediaharvester.model.Permission.SEE_RAW_PAYLOADS;
import static com.harvester.socialmediaharvester.model.Permission.START_RUNS;
import static com.harvester.socialmediaharvester.model.Permission.USE_ACTUATOR;
import static com.harvester.socialmediaharvester.model.Permission.WORK_ALERTS;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.web.server.DelegatingServerAuthenticationEntryPoint;
import org.springframework.security.web.server.DelegatingServerAuthenticationEntryPoint.DelegateEntry;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.ServerAuthenticationSuccessHandler;
import org.springframework.security.web.server.authentication.logout.HttpStatusReturningServerLogoutSuccessHandler;
import org.springframework.security.web.server.csrf.CsrfWebFilter;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.AndServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.NegatedServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;

import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.model.Permission;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.security.CsrfRefusedHandler;
import com.harvester.socialmediaharvester.security.NotAvailableToYourRoleHandler;
import com.harvester.socialmediaharvester.security.ProblemDetailAuthenticationEntryPoint;
import com.harvester.socialmediaharvester.security.SignInRedirectEntryPoint;
import com.harvester.socialmediaharvester.security.SignedInAccountRefreshFilter;

/**
 * Form sign-in on {@link ServerHttpSecurity} (ADR 0010) and every check of a {@link Permission}'s role (ADR 0016).
 * Signed out, pages redirect to the frontend's /login; the API and refused sign-in or sign-out answer a problem.
 */@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class SecurityConfig {

	private static final String ADMIN = Role.ADMIN.name();
	private static final String META_CALLBACKS = "/api/meta/*";

	private static final ServerAuthenticationSuccessHandler NO_CONTENT = (filterExchange, authentication) -> {
		filterExchange.getExchange().getResponse().setStatusCode(HttpStatus.NO_CONTENT);
		return filterExchange.getExchange().getResponse().setComplete();
	};

	private static String roleOf(Permission permission) {
		return permission.role().name();
	}

	@Bean
	SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ApiProblems problems,
			ReactiveUserDetailsService users, Resource frontendIndex) {
		ProblemDetailAuthenticationEntryPoint signInRequired = new ProblemDetailAuthenticationEntryPoint(problems);
		DelegateEntry apiRefused = new DelegateEntry(problems.apiRequests(), signInRequired);
		DelegatingServerAuthenticationEntryPoint entryPoint =
				new DelegatingServerAuthenticationEntryPoint(List.of(apiRefused));
		entryPoint.setDefaultEntryPoint(new SignInRedirectEntryPoint());
		ServerWebExchangeMatcher changesExceptMetaCallbacks = new AndServerWebExchangeMatcher(
				CsrfWebFilter.DEFAULT_CSRF_MATCHER,
				new NegatedServerWebExchangeMatcher(ServerWebExchangeMatchers.pathMatchers(META_CALLBACKS)));

		return http
				.authorizeExchange(exchanges -> exchanges
						// The sign-in page asks for its session's CSRF token before posting the email and password.
						.pathMatchers(HttpMethod.GET, "/api/csrf").permitAll()
						.pathMatchers(SignInRedirectEntryPoint.SIGN_IN_PAGE, "/assets/**", "/favicon.ico",
								"/actuator/health", "/actuator/health/**")
								.permitAll()
						// Account owners are not users of the app: a usable Connect Link is their only access.
						.pathMatchers("/connect/**", "/api/connect/**").permitAll()
						// Meta's callbacks (#50) prove themselves with Meta's signed request; a deletion's status
						// page is found by its confirmation code.
						.pathMatchers(HttpMethod.POST, META_CALLBACKS).permitAll()
						.pathMatchers(HttpMethod.GET, "/data-deletion/*", "/api/data-deletion/*").permitAll()
						.pathMatchers("/actuator", "/actuator/**").hasRole(roleOf(USE_ACTUATOR))
						.pathMatchers(HttpMethod.GET, "/api/me").authenticated()
						.pathMatchers("/api/brands/*/connect-links").hasRole(roleOf(MANAGE_AUTHORIZATIONS))
						.pathMatchers("/api/posts/*/raw-payload").hasRole(roleOf(SEE_RAW_PAYLOADS))
						.pathMatchers(HttpMethod.GET, "/api/brands", "/api/brands/**", "/api/handles",
								"/api/handles/**", "/api/posts", "/api/posts/*", "/api/platforms")
								.hasRole(roleOf(READ_DATA))
						.pathMatchers(HttpMethod.POST, "/api/manual-runs", "/api/handles/*/restart")
								.hasRole(roleOf(START_RUNS))
						.pathMatchers(HttpMethod.GET, "/api/manual-runs/estimate").hasRole(roleOf(START_RUNS))
						.pathMatchers(HttpMethod.GET, "/api/rate-limits", "/api/rate-limits/flags")
								.hasRole(roleOf(SEE_RATE_LIMITS))
						.pathMatchers(HttpMethod.GET, "/api/collection-runs").hasRole(roleOf(SEE_COLLECTION_RUNS))
						.pathMatchers("/api/alerts", "/api/alerts/**").hasRole(roleOf(WORK_ALERTS))
						.pathMatchers("/api/users", "/api/users/**").hasRole(roleOf(MANAGE_USERS))
						.pathMatchers("/api/authorizations", "/api/authorizations/**", "/api/connect-links",
								"/api/connect-links/**").hasRole(roleOf(MANAGE_AUTHORIZATIONS))
						.pathMatchers("/api/deletion-log", "/api/purges", "/api/platforms/*/purges")
								.hasRole(roleOf(MANAGE_PURGES))
						// Reading them is READ_DATA, above; everything else on a Brand or Handle changes it.
						.pathMatchers("/api/brands/**", "/api/handles/**").hasRole(roleOf(MANAGE_BRANDS_AND_HANDLES))
						// An API endpoint without a rule above is Admin-only until it is given one.
						.pathMatchers("/api/**").hasRole(ADMIN)
						.anyExchange().authenticated())
				// Meta posts its callbacks server to server, without our CSRF token; the signature replaces it.
				.csrf(csrf -> csrf.requireCsrfProtectionMatcher(changesExceptMetaCallbacks)
						.accessDeniedHandler(new CsrfRefusedHandler(problems)))
				// loginPage keeps Spring's generated sign-in page away; the frontend draws it at /login.
				.formLogin(form -> form.loginPage(SignInRedirectEntryPoint.SIGN_IN_PAGE)
						.authenticationSuccessHandler(NO_CONTENT)
						.authenticationFailureHandler((filterExchange, refused) ->
								problems.writeWrongEmailOrPassword(filterExchange.getExchange())))
				.logout(logout -> logout
						.logoutSuccessHandler(new HttpStatusReturningServerLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
				// The page asked for before signing in rides along to /login as next, so the server remembers nothing.
				.requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
				.addFilterBefore(new SignedInAccountRefreshFilter(users), SecurityWebFiltersOrder.AUTHORIZATION)
				.exceptionHandling(handling -> handling
						.authenticationEntryPoint(entryPoint)
						.accessDeniedHandler(new NotAvailableToYourRoleHandler(problems, frontendIndex)))
				.build();
	}
}
