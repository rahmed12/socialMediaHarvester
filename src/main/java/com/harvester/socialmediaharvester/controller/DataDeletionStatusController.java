package com.harvester.socialmediaharvester.controller;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.ISpringWebFluxTemplateEngine;

import com.harvester.socialmediaharvester.exception.DataDeletionRequestNotFoundException;
import com.harvester.socialmediaharvester.model.DataDeletionRequest;
import com.harvester.socialmediaharvester.service.SignedCallbackService;

import reactor.core.publisher.Mono;

/**
 * The status page of a Meta Data Deletion Request, the URL Meta was answered with: public, found by the
 * confirmation code alone, and showing only whether the deletion is waiting or done.
 */
@Controller
public class DataDeletionStatusController {

	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ENGLISH)
			.withZone(ZoneOffset.UTC);

	private final SignedCallbackService callbacks;
	private final ISpringWebFluxTemplateEngine templates;

	public DataDeletionStatusController(SignedCallbackService callbacks, ISpringWebFluxTemplateEngine templates) {
		this.callbacks = callbacks;
		this.templates = templates;
	}

	@GetMapping("/data-deletion/{confirmationCode}")
	Mono<ResponseEntity<String>> status(@PathVariable String confirmationCode) {
		return callbacks.deletionRequest(confirmationCode)
				.map(request -> page(HttpStatus.OK, Map.of("found", true, "code", request.confirmationCode(),
						"receivedAt", when(request.requestedAt()), "status", status(request))))
				.onErrorResume(DataDeletionRequestNotFoundException.class,
						missing -> Mono.just(page(HttpStatus.NOT_FOUND, Map.of("found", false))));
	}

	private static String status(DataDeletionRequest request) {
		return request.isCompleted() ? "Completed on " + when(request.completedAt())
				+ ": the data we received under your authorizations has been deleted."
				: "Waiting for the next daily purge, which deletes the data within a day.";
	}

	private static String when(Instant instant) {
		return WHEN.format(instant);
	}

	private ResponseEntity<String> page(HttpStatus status, Map<String, Object> variables) {
		Context context = new Context(Locale.ENGLISH);
		context.setVariables(variables);
		return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML)
				.body(templates.process("data-deletion-status", context));
	}
}
