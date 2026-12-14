package com.harvester.socialmediaharvester.exception;

import java.net.URI;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ResolvableType;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.codec.HttpMessageWriter;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponse;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import reactor.core.publisher.Mono;

/**
 * Every API error response: which requests are API requests, and the {@link ProblemDetail} written for them.
 * The wording is fixed here so no exception message reaches a client; Spring's error hooks adapt onto this.
 */
@Component
public class ApiProblems {

	private static final Logger log = LoggerFactory.getLogger(ApiProblems.class);

	private static final PathPattern API_PATHS = PathPatternParser.defaultInstance.parse("/api/**");

	/** The detail of every 401 but a refused sign-in. */
	public static final String SIGN_IN = "Sign in";

	public static final String WRONG_EMAIL_OR_PASSWORD = "Wrong email or password.";

	public static final String COULD_NOT_SIGN_OUT = "Could not sign out. Try again.";

	/** Where the frontend posts to sign out; {@link #couldNotSignOut} is that path's only refusal. */
	public static final String SIGN_OUT_SEGMENT = "logout";
	public static final String SIGN_OUT_PATH = "/" + SIGN_OUT_SEGMENT;

	/** The wording for a 403, shared with the page a role can't open. */
	public static final String NOT_AVAILABLE_TO_YOUR_ROLE = "Not available to your role";

	private static final ResolvableType PROBLEM = ResolvableType.forClass(ProblemDetail.class);

	private final HttpMessageWriter<ProblemDetail> writer;

	@SuppressWarnings("unchecked")
	public ApiProblems(ServerCodecConfigurer codecs) {
		this.writer = codecs.getWriters().stream()
				.filter(candidate -> candidate.canWrite(PROBLEM, MediaType.APPLICATION_PROBLEM_JSON))
				.map(candidate -> (HttpMessageWriter<ProblemDetail>) candidate)
				.findFirst()
				.orElseThrow(() -> new IllegalStateException("No codec writes application/problem+json"));
	}

	/** Whether the request is to the API, so its errors are answered with a {@link ProblemDetail}. */
	public boolean isApiRequest(ServerWebExchange exchange) {
		return API_PATHS.matches(exchange.getRequest().getPath().pathWithinApplication());
	}

	/** {@link #isApiRequest} as a Spring Security matcher. */
	public ServerWebExchangeMatcher apiRequests() {
		return exchange -> isApiRequest(exchange) ? MatchResult.match() : MatchResult.notMatch();
	}

	/**
	 * A problem with the status's standard title, naming the failing request path. A 401 is
	 * always {@link #signInRequired}, whoever asks for it.
	 */
	public ProblemDetail build(HttpStatusCode status, ServerWebExchange exchange) {
		if (status.value() == HttpStatus.UNAUTHORIZED.value()) {
			return signInRequired(exchange);
		}
		return withStatus(status, exchange);
	}

	/**
	 * A problem with the status's standard title and app-written wording as detail, never an exception message.
	 * A 401 stays {@link #signInRequired}.
	 */
	public ProblemDetail build(HttpStatusCode status, String detail, ServerWebExchange exchange) {
		ProblemDetail problem = build(status, exchange);
		if (status.value() != HttpStatus.UNAUTHORIZED.value()) {
			problem.setDetail(detail);
		}
		return problem;
	}

	/**
	 * 401 "Sign in": the frontend sends the person to the sign-in page. Every 401 but a refused sign-in is this one.
	 */
	public ProblemDetail signInRequired(ServerWebExchange exchange) {
		ProblemDetail problem = withStatus(HttpStatus.UNAUTHORIZED, exchange);
		problem.setDetail(SIGN_IN);
		return problem;
	}

	private static ProblemDetail withStatus(HttpStatusCode status, ServerWebExchange exchange) {
		ProblemDetail problem = ProblemDetail.forStatus(status);
		problem.setInstance(URI.create(exchange.getRequest().getPath().value()));
		return problem;
	}

	/**
	 * 401 "Wrong email or password." for a refused sign-in. It names neither which was wrong nor whether the email
	 * has an account, so the answer can't be used to find accounts.
	 */
	public ProblemDetail wrongEmailOrPassword(ServerWebExchange exchange) {
		ProblemDetail problem = withStatus(HttpStatus.UNAUTHORIZED, exchange);
		problem.setDetail(WRONG_EMAIL_OR_PASSWORD);
		return problem;
	}

	/** 403 "Could not sign out. Try again.": sign-out came without the session's CSRF token, so the session stays. */
	public ProblemDetail couldNotSignOut(ServerWebExchange exchange) {
		ProblemDetail problem = withStatus(HttpStatus.FORBIDDEN, exchange);
		problem.setDetail(COULD_NOT_SIGN_OUT);
		return problem;
	}

	/** 403 "Not available to your role": the signed-in role may not use this endpoint. */
	public ProblemDetail notAvailableToYourRole(ServerWebExchange exchange) {
		ProblemDetail problem = withStatus(HttpStatus.FORBIDDEN, exchange);
		problem.setDetail(NOT_AVAILABLE_TO_YOUR_ROLE);
		return problem;
	}

	/** Writes {@link #notAvailableToYourRole}. */
	public Mono<Void> writeNotAvailableToYourRole(ServerWebExchange exchange) {
		return write(exchange, notAvailableToYourRole(exchange));
	}

	/** Writes {@link #wrongEmailOrPassword}. */
	public Mono<Void> writeWrongEmailOrPassword(ServerWebExchange exchange) {
		return write(exchange, wrongEmailOrPassword(exchange));
	}

	/** Writes {@link #couldNotSignOut}. */
	public Mono<Void> writeCouldNotSignOut(ServerWebExchange exchange) {
		return write(exchange, couldNotSignOut(exchange));
	}

	/** Writes {@link #signInRequired}. */
	public Mono<Void> writeSignInRequired(ServerWebExchange exchange) {
		return write(exchange, signInRequired(exchange));
	}

	/**
	 * Writes the problem for a failure no controller advice handled: a Spring web error keeps
	 * its status and headers (such as {@code Allow}), anything else is logged and answers 500.
	 */
	public Mono<Void> writeFailure(ServerWebExchange exchange, Throwable failure) {
		if (failure instanceof ErrorResponse error) {
			exchange.getResponse().getHeaders().addAll(error.getHeaders());
			return write(exchange, build(error.getStatusCode(), exchange));
		}
		log.error("Unexpected failure handling {} {}", exchange.getRequest().getMethod(),
				exchange.getRequest().getPath(), failure);
		return write(exchange, build(HttpStatus.INTERNAL_SERVER_ERROR, exchange));
	}

	private Mono<Void> write(ServerWebExchange exchange, ProblemDetail problem) {
		ServerHttpResponse response = exchange.getResponse();
		response.setStatusCode(HttpStatusCode.valueOf(problem.getStatus()));
		return writer.write(Mono.just(problem), PROBLEM, MediaType.APPLICATION_PROBLEM_JSON, response, Map.of());
	}
}
