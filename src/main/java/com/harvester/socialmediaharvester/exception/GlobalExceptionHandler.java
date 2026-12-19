package com.harvester.socialmediaharvester.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

import com.harvester.socialmediaharvester.dto.RetryResponse;
import com.harvester.socialmediaharvester.model.DayRule;

import reactor.core.publisher.Mono;

/**
 * The one place an exception becomes a status and an {@link ApiProblems} body, so no Spring wording reaches a client.
 * {@code AccessDeniedException} and {@code AuthenticationException} go to Spring Security ({@code SecurityConfig}).
 */
@RestControllerAdvice(annotations = RestController.class)
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	/** The problem properties the Connect screens read: the permissions to grant, and the Platform Login to retry. */
	private static final String MISSING_PERMISSIONS = "missingPermissions";
	private static final String RETRY = "retry";

	private final ApiProblems problems;

	public GlobalExceptionHandler(ApiProblems problems) {
		this.problems = problems;
	}

	/**
	 * The account behind the session no longer exists: end the session too, so its cookie can't keep a
	 * deleted account signed in. {@link ApiProblems#build} makes every 401 the sign-in-required problem.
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

	@ExceptionHandler(UsernameAlreadyInUseException.class)
	Mono<ResponseEntity<Object>> usernameAlreadyInUse(UsernameAlreadyInUseException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT,
				"The username " + failure.username() + " is already in use", exchange);
	}

	@ExceptionHandler(BrandNotFoundException.class)
	Mono<ResponseEntity<Object>> brandNotFound(BrandNotFoundException failure, ServerWebExchange exchange) {
		return handleExceptionInternal(failure, null, null, HttpStatus.NOT_FOUND, exchange);
	}

	@ExceptionHandler(HandleNotFoundException.class)
	Mono<ResponseEntity<Object>> handleNotFound(HandleNotFoundException failure, ServerWebExchange exchange) {
		return handleExceptionInternal(failure, null, null, HttpStatus.NOT_FOUND, exchange);
	}

	@ExceptionHandler(PostNotFoundException.class)
	Mono<ResponseEntity<Object>> postNotFound(PostNotFoundException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.NOT_FOUND, "Post not found", exchange);
	}

	@ExceptionHandler(PageSizeOutOfRangeException.class)
	Mono<ResponseEntity<Object>> pageSizeOutOfRange(PageSizeOutOfRangeException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST,
				"Page size must be between 1 and " + failure.maxPageSize() + ", and the page 0 or more", exchange);
	}

	@ExceptionHandler(PublishedRangeReversedException.class)
	Mono<ResponseEntity<Object>> publishedRangeReversed(PublishedRangeReversedException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST, "publishedFrom (" + failure.publishedFrom()
				+ ") must be on or before publishedTo (" + failure.publishedTo() + ")", exchange);
	}

	@ExceptionHandler(ConnectLinkNotFoundException.class)
	Mono<ResponseEntity<Object>> connectLinkNotFound(ConnectLinkNotFoundException failure,
			ServerWebExchange exchange) {
		return handleExceptionInternal(failure, null, null, HttpStatus.NOT_FOUND, exchange);
	}

	@ExceptionHandler(DataDeletionRequestNotFoundException.class)
	Mono<ResponseEntity<Object>> dataDeletionRequestNotFound(DataDeletionRequestNotFoundException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.NOT_FOUND, "No deletion request has this confirmation code", exchange);
	}

	@ExceptionHandler(ConnectLinkNotUsableException.class)
	Mono<ResponseEntity<Object>> connectLinkNotUsable(ConnectLinkNotUsableException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.NOT_FOUND,
				"This Connect Link has expired or was cancelled. Ask the person who sent it for a new one", exchange);
	}

	@ExceptionHandler(ConnectOptionNotFoundException.class)
	Mono<ResponseEntity<Object>> connectOptionNotFound(ConnectOptionNotFoundException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.NOT_FOUND, "This Connect option does not exist.", exchange);
	}

	@ExceptionHandler(NotAReturnAddressException.class)
	Mono<ResponseEntity<Object>> notAReturnAddress(NotAReturnAddressException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST,
				"The recorded consent page sends owners back only to this app's Platform callbacks", exchange);
	}

	@ExceptionHandler(PlatformLoginNotMatchedException.class)
	Mono<ResponseEntity<Object>> platformLoginNotMatched(PlatformLoginNotMatchedException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST, "This sign-in does not belong to a Connect Link opened in "
				+ "this browser. Open your Connect Link again", exchange);
	}

	/** The reason's own problem, and the Platform Login the owner may start again. */
	@ExceptionHandler(PlatformLoginFailedException.class)
	Mono<ResponseEntity<Object>> platformLoginFailed(PlatformLoginFailedException failure,
			ServerWebExchange exchange) {
		ProblemDetail problem = switch (failure.reason()) {
			case PlatformLoginDeclinedException declined -> problems.build(HttpStatus.BAD_REQUEST,
					"You did not grant access, so nothing was connected", exchange);
			case MissingPermissionsException missing -> missingPermissionsProblem(missing, exchange);
			case PlatformRateLimitReachedException limitReached -> rateLimitReachedProblem(limitReached, exchange);
			case PlatformCallFailedException callFailed -> callFailedProblem(callFailed, exchange);
		};
		problem.setProperty(RETRY, new RetryResponse(failure.platformKey()));
		return answer(failure, problem, exchange);
	}

	@ExceptionHandler(MissingPermissionsException.class)
	Mono<ResponseEntity<Object>> missingPermissions(MissingPermissionsException failure,
			ServerWebExchange exchange) {
		return answer(failure, missingPermissionsProblem(failure, exchange), exchange);
	}

	@ExceptionHandler(BrandNameInUseException.class)
	Mono<ResponseEntity<Object>> brandNameInUse(BrandNameInUseException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT, "A Brand with this name already exists", exchange);
	}

	@ExceptionHandler(UnknownPlatformException.class)
	Mono<ResponseEntity<Object>> unknownPlatform(UnknownPlatformException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST, "There is no Platform with this key", exchange);
	}

	@ExceptionHandler(PlatformSwitchedOffException.class)
	Mono<ResponseEntity<Object>> platformSwitchedOff(PlatformSwitchedOffException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT, failure.platformName() + " is switched off", exchange);
	}

	@ExceptionHandler(UnknownHandleNameException.class)
	Mono<ResponseEntity<Object>> unknownHandleName(UnknownHandleNameException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST, failure.platformName() + " has no Handle with this name",
				exchange);
	}

	/** The Platform plug-in names the account kind, the switch and the approval it waits for. */
	@ExceptionHandler(AccountNotCollectableException.class)
	Mono<ResponseEntity<Object>> accountNotCollectable(AccountNotCollectableException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST, "Only our own " + failure.platformName() + " "
				+ failure.accountKind() + "s can be collected while " + failure.switchKey() + " is off ("
				+ failure.approver() + " hasn't approved " + failure.permission() + " yet), and this "
				+ failure.accountKind() + " isn't one of ours", exchange);
	}

	@ExceptionHandler(HandleNameOfAnotherAccountException.class)
	Mono<ResponseEntity<Object>> handleNameOfAnotherAccount(HandleNameOfAnotherAccountException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST,
				"This name belongs to another " + failure.platformName() + " account", exchange);
	}

	@ExceptionHandler(HandleAlreadyTrackedException.class)
	Mono<ResponseEntity<Object>> handleAlreadyTracked(HandleAlreadyTrackedException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT,
				"This Handle is already tracked under the Brand " + failure.brandName(), exchange);
	}

	@ExceptionHandler(AlertNotFoundException.class)
	Mono<ResponseEntity<Object>> alertNotFound(AlertNotFoundException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.NOT_FOUND, "Alert not found", exchange);
	}

	@ExceptionHandler(AlertClosedException.class)
	Mono<ResponseEntity<Object>> alertClosed(AlertClosedException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT, "This alert is closed: its problem has cleared", exchange);
	}

	@ExceptionHandler(AuthorizationNotFoundException.class)
	Mono<ResponseEntity<Object>> authorizationNotFound(AuthorizationNotFoundException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.NOT_FOUND, "Authorization not found", exchange);
	}

	@ExceptionHandler(AuthorizationEndedException.class)
	Mono<ResponseEntity<Object>> authorizationEnded(AuthorizationEndedException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT, "This Authorization has already ended.", exchange);
	}

	@ExceptionHandler(AuthorizationNotTurnedBackOnException.class)
	Mono<ResponseEntity<Object>> authorizationNotTurnedBackOn(AuthorizationNotTurnedBackOnException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT, failure.detail(), exchange);
	}

	@ExceptionHandler(InvalidSignedRequestException.class)
	Mono<ResponseEntity<Object>> invalidSignedRequest(InvalidSignedRequestException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST, "The request is not signed by Meta for this app", exchange);
	}

	@ExceptionHandler(HandleStoppedException.class)
	Mono<ResponseEntity<Object>> handleStopped(HandleStoppedException failure, ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.CONFLICT, "This Handle is stopped; restart it first", exchange);
	}

	/** Our own credential failing is a Platform outage an Admin must fix, not a problem with the Handle asked for. */
	@ExceptionHandler(SystemCredentialFailedException.class)
	Mono<ResponseEntity<Object>> systemCredentialFailed(SystemCredentialFailedException failure,
			ServerWebExchange exchange) {
		log.warn(failure.getMessage());
		return withDetail(failure, HttpStatus.BAD_GATEWAY, failure.platformName()
				+ "'s System Credential failed; an Admin must fix it before anything can be read there",
				exchange);
	}

	@ExceptionHandler(InvalidScheduleException.class)
	Mono<ResponseEntity<Object>> invalidSchedule(InvalidScheduleException failure, ServerWebExchange exchange) {
		String detail = switch (failure.reason()) {
			case NO_TIMES -> "A Collection Schedule needs at least one time";
			case NO_DAY_RULE -> "Pick a day rule";
			case NO_WEEKDAYS -> "Pick at least one weekday";
			case MONTH_DAYS_OUT_OF_RANGE -> "Pick days of the month from 1 to 31";
			case EVERY_N_DAYS_OUT_OF_RANGE -> "Every N days needs N from 1 to " + DayRule.MOST_DAYS_APART;
			case NO_START_DATE -> "Every N days needs a start date";
			case NEVER_RUNS -> "This schedule never runs";
		};
		return withDetail(failure, HttpStatus.BAD_REQUEST, detail, exchange);
	}

	@ExceptionHandler(InvalidManualRunScopeException.class)
	Mono<ResponseEntity<Object>> invalidManualRunScope(InvalidManualRunScopeException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST,
				"A Manual Run covers one Handle, one Brand (on one Platform or all of them) or one whole Platform",
				exchange);
	}

	@ExceptionHandler(PlatformPurgeNotConfirmedException.class)
	Mono<ResponseEntity<Object>> platformPurgeNotConfirmed(PlatformPurgeNotConfirmedException failure,
			ServerWebExchange exchange) {
		return withDetail(failure, HttpStatus.BAD_REQUEST,
				"Type the Platform's name, " + failure.platformName() + ", to confirm the purge", exchange);
	}

	/** A Platform's API failing is not our failure: 502, so the person knows to try again later. */
	@ExceptionHandler(PlatformCallFailedException.class)
	Mono<ResponseEntity<Object>> platformCallFailed(PlatformCallFailedException failure, ServerWebExchange exchange) {
		return answer(failure, callFailedProblem(failure, exchange), exchange);
	}

	/** A lookup the Platform's Rate Limit has no room for: 503, as the room comes back when the limit resets. */
	@ExceptionHandler(PlatformRateLimitReachedException.class)
	Mono<ResponseEntity<Object>> platformRateLimitReached(PlatformRateLimitReachedException failure,
			ServerWebExchange exchange) {
		return answer(failure, rateLimitReachedProblem(failure, exchange), exchange);
	}

	private ProblemDetail missingPermissionsProblem(MissingPermissionsException failure, ServerWebExchange exchange) {
		ProblemDetail problem = problems.build(HttpStatus.BAD_REQUEST,
				"Please grant these permissions, then try again:", exchange);
		problem.setProperty(MISSING_PERMISSIONS, failure.missingPermissions());
		return problem;
	}

	private ProblemDetail callFailedProblem(PlatformCallFailedException failure, ServerWebExchange exchange) {
		log.warn("{} API call failed", failure.platformName(), failure);
		return problems.build(HttpStatus.BAD_GATEWAY,
				failure.platformName() + " did not answer as expected; try again later", exchange);
	}

	private ProblemDetail rateLimitReachedProblem(PlatformRateLimitReachedException failure,
			ServerWebExchange exchange) {
		return problems.build(HttpStatus.SERVICE_UNAVAILABLE,
				failure.platformName() + "'s Rate Limit for today is used up; try again after it resets", exchange);
	}

	private Mono<ResponseEntity<Object>> withDetail(Exception failure, HttpStatus status, String detail,
			ServerWebExchange exchange) {
		return answer(failure, problems.build(status, detail, exchange), exchange);
	}

	private Mono<ResponseEntity<Object>> answer(Exception failure, ProblemDetail problem, ServerWebExchange exchange) {
		return super.handleExceptionInternal(failure, problem, null, HttpStatusCode.valueOf(problem.getStatus()),
				exchange);
	}

	/** Every response this advice writes: the body Spring or a handler offers is replaced by the API's problem. */
	@Override
	protected Mono<ResponseEntity<Object>> handleExceptionInternal(Exception failure, Object body,
			HttpHeaders headers, HttpStatusCode status, ServerWebExchange exchange) {
		return super.handleExceptionInternal(failure, problems.build(status, exchange), headers, status, exchange);
	}
}
