package com.harvester.socialmediaharvester.controller;

import java.net.URI;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.model.RecordedConsent;
import com.harvester.socialmediaharvester.service.ConnectService;

@RestController
@Profile("local")
public class RecordedConsentController {

	public static final String PATH = "/connect/recorded-consent";

	private final ConnectService connect;

	public RecordedConsentController(ConnectService connect) {
		this.connect = connect;
	}

	@GetMapping(PATH)
	ResponseEntity<Void> approve(@RequestParam("redirect_uri") String returnAddress, @RequestParam String state) {
		URI approved = UriComponentsBuilder.fromUri(connect.ownReturnAddress(returnAddress))
				.queryParam("code", RecordedConsent.CODE)
				.queryParam("state", "{state}")
				.encode()
				.buildAndExpand(state)
				.toUri();
		return ResponseEntity.status(HttpStatus.FOUND).location(approved).build();
	}
}
