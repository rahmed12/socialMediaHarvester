package com.harvester.socialmediaharvester.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.ChangeRoleRequest;
import com.harvester.socialmediaharvester.dto.CreateUserRequest;
import com.harvester.socialmediaharvester.dto.RenameUserRequest;
import com.harvester.socialmediaharvester.dto.ResetPasswordRequest;
import com.harvester.socialmediaharvester.dto.UserResponse;
import com.harvester.socialmediaharvester.model.UserAccount;
import com.harvester.socialmediaharvester.service.UserAccountService;

import jakarta.validation.Valid;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** {@code /api/users}: the Users screen, Admin only (SecurityConfig). */
@RestController
public class UserController {

	private final UserAccountService accounts;

	public UserController(UserAccountService accounts) {
		this.accounts = accounts;
	}

	@GetMapping("/api/users")
	Flux<UserResponse> list() {
		return accounts.findAll().map(UserController::toResponse);
	}

	@PostMapping("/api/users")
	@ResponseStatus(HttpStatus.CREATED)
	Mono<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
		return accounts.create(request.email(), request.username(), request.temporaryPassword(), request.role())
				.map(UserController::toResponse);
	}

	@PutMapping("/api/users/{id}/role")
	Mono<UserResponse> changeRole(@PathVariable long id, @Valid @RequestBody ChangeRoleRequest request) {
		return accounts.changeRole(id, request.role()).map(UserController::toResponse);
	}

	@PutMapping("/api/users/{id}/username")
	Mono<UserResponse> rename(@PathVariable long id, @Valid @RequestBody RenameUserRequest request) {
		return accounts.rename(id, request.username()).map(UserController::toResponse);
	}

	@PutMapping("/api/users/{id}/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	Mono<Void> resetPassword(@PathVariable long id, @Valid @RequestBody ResetPasswordRequest request) {
		return accounts.resetPassword(id, request.temporaryPassword());
	}

	@PostMapping("/api/users/{id}/disable")
	Mono<UserResponse> disable(@PathVariable long id) {
		return accounts.disable(id).map(UserController::toResponse);
	}

	private static UserResponse toResponse(UserAccount account) {
		return new UserResponse(account.id(), account.username(), account.role(), account.disabled(),
				account.createdAt());
	}
}
