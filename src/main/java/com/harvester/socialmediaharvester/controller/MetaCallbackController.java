package com.harvester.socialmediaharvester.controller;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import com.harvester.socialmediaharvester.dto.DataDeletionAnswer;
import com.harvester.socialmediaharvester.service.SignedCallbackService;

import reactor.core.publisher.Mono;

/**
 * Meta's deauthorize and Data Deletion callbacks: public, no CSRF (SecurityConfig); {@code signed_request} is checked.
 * Register {@code <harvester.connect.public-url>}{@value #DEAUTHORIZE} and {@value #DATA_DELETION} in the Meta app.
 */
@RestController
public class MetaCallbackController {

	static final String DEAUTHORIZE = "/api/meta/deauthorize";
	static final String DATA_DELETION = "/api/meta/data-deletion";
	private static final String SIGNED_REQUEST = "signed_request";

	private final SignedCallbackService callbacks;

	public MetaCallbackController(SignedCallbackService callbacks) {
		this.callbacks = callbacks;
	}

	@PostMapping(path = DEAUTHORIZE, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
	Mono<Void> deauthorize(ServerWebExchange exchange) {
		return signedRequest(exchange).flatMap(callbacks::deauthorize);
	}

	@PostMapping(path = DATA_DELETION, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
	Mono<DataDeletionAnswer> requestDeletion(ServerWebExchange exchange) {
		return signedRequest(exchange)
				.flatMap(callbacks::requestDeletion)
				.map(request -> new DataDeletionAnswer(callbacks.statusPageOf(request).toString(),
						request.confirmationCode()));
	}

	/** The form field, or an empty text when Meta's field is missing, which no Platform's login vouches for. */
	private static Mono<String> signedRequest(ServerWebExchange exchange) {
		return exchange.getFormData()
				.map(form -> {
					String value = form.getFirst(SIGNED_REQUEST);
					return value == null ? "" : value;
				});
	}
}
