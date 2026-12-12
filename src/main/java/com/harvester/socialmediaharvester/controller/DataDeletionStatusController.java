package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.DataDeletionStatusResponse;
import com.harvester.socialmediaharvester.model.DataDeletionRequest;
import com.harvester.socialmediaharvester.service.SignedCallbackService;

import reactor.core.publisher.Mono;

/**
 * Where a Meta Data Deletion Request stands, for the status page Meta was answered with: public, found by the
 * confirmation code alone, and saying only whether the deletion is waiting or done.
 */
@RestController
public class DataDeletionStatusController {

	private final SignedCallbackService callbacks;

	public DataDeletionStatusController(SignedCallbackService callbacks) {
		this.callbacks = callbacks;
	}

	@GetMapping("/api/data-deletion/{confirmationCode}")
	Mono<DataDeletionStatusResponse> status(@PathVariable String confirmationCode) {
		return callbacks.deletionRequest(confirmationCode).map(DataDeletionStatusController::toResponse);
	}

	private static DataDeletionStatusResponse toResponse(DataDeletionRequest request) {
		return new DataDeletionStatusResponse(request.confirmationCode(), request.requestedAt(), request.completedAt());
	}
}
