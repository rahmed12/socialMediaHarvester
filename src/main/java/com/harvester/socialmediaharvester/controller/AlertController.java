package com.harvester.socialmediaharvester.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.AlertResponse;
import com.harvester.socialmediaharvester.model.Alert;
import com.harvester.socialmediaharvester.service.AlertService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The Alerts screen: Operators and Admins only (SecurityConfig). */
@RestController
public class AlertController {

	private final AlertService alerts;

	public AlertController(AlertService alerts) {
		this.alerts = alerts;
	}

	@GetMapping("/api/alerts")
	Flux<AlertResponse> alerts() {
		return alerts.shown().map(AlertController::toResponse);
	}

	@PostMapping("/api/alerts/{id}/acknowledgement")
	Mono<AlertResponse> acknowledge(@PathVariable long id, @AuthenticationPrincipal UserDetails principal) {
		return alerts.acknowledge(id, principal.getUsername()).map(AlertController::toResponse);
	}

	private static AlertResponse toResponse(Alert alert) {
		return new AlertResponse(alert.id(), alert.kind(), alert.kind().level(), alert.state(), alert.handleId(),
				alert.handleName(), alert.message(), alert.raisedAt(), alert.acknowledgedAt(), alert.acknowledgedBy(),
				alert.closedAt());
	}
}
