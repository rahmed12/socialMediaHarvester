package com.harvester.socialmediaharvester.exception;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.reactive.result.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;

import reactor.core.publisher.Mono;

/**
 * The one place an application exception becomes an HTTP status and a {@link ProblemDetail},
 * built by {@link ApiProblems}. Covers the REST API only; server-rendered pages keep their
 * own handling. Spring's own web errors, handled by {@link ResponseEntityExceptionHandler},
 * keep their status but take their body from {@link ApiProblems} too, so none of Spring's
 * wording reaches a client. {@code AccessDeniedException} and
 * {@code AuthenticationException} are deliberately not handled here, so they reach
 * Spring Security as configured in {@code SecurityConfig}.
 */
@RestControllerAdvice(annotations = RestController.class)
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private final ApiProblems problems;

	public GlobalExceptionHandler(ApiProblems problems) {
		this.problems = problems;
	}

	/**
	 * The account behind the session no longer exists, so the session is ended as well: the old
	 * session cookie must not keep a deleted account signed in. The person has to sign in again,
	 * and {@link ApiProblems#build} makes every 401 the sign-in-required problem.
	 */
	@ExceptionHandler(SignedInAccountNotFoundException.class)
	Mono<ResponseEntity<Object>> signedInAccountNotFound(SignedInAccountNotFoundException failure,
			ServerWebExchange exchange) {
		return exchange.getSession()
				.flatMap(WebSession::invalidate)
				.then(handleExceptionInternal(failure, null, null, HttpStatus.UNAUTHORIZED, exchange));
	}

	@ExceptionHandler(UserAccountNotFoundException.class)
	Mono<ResponseEntity<Object>> userAccountNotFound(UserAccountNotFoundException failure,
			ServerWebExchange exchange) {
		return handleExceptionInternal(failure, null, null, HttpStatus.NOT_FOUND, exchange);
	}

	@ExceptionHandler(EmailAlreadyInUseException.class)
	Mono<ResponseEntity<Object>> emailAlreadyInUse(EmailAlreadyInUseException failure, ServerWebExchange exchange) {
		return handleExceptionInternal(failure, null, null, HttpStatus.CONFLICT, exchange);
	}

	/** Every response this advice writes: the body Spring or a handler offers is replaced by the API's problem. */
	@Override
	protected Mono<ResponseEntity<Object>> handleExceptionInternal(Exception failure, Object body,
			HttpHeaders headers, HttpStatusCode status, ServerWebExchange exchange) {
		return super.handleExceptionInternal(failure, problems.build(status, exchange), headers, status, exchange);
	}
}
