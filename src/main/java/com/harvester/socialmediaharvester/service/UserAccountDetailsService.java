package com.harvester.socialmediaharvester.service;

import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.model.Role;

import reactor.core.publisher.Mono;

/**
 * Finds who is signing in by email (any case); the principal's name is the stored email. A disabled account is
 * treated as unknown, so its sign-in fails like a wrong password and says nothing about the account.
 */
@Service
public class UserAccountDetailsService implements ReactiveUserDetailsService {

	private final UserAccountService accounts;

	public UserAccountDetailsService(UserAccountService accounts) {
		this.accounts = accounts;
	}

	@Override
	public Mono<UserDetails> findByUsername(String email) {
		return accounts.findByEmail(email)
				.filter(account -> !account.disabled())
				.map(account -> User.withUsername(account.email())
						.password(account.passwordHash())
						.roles(roleNames(account.role()))
						.build());
	}

	/** An Admin also holds the Operator and Viewer roles, so a rule for a lower role admits higher ones. */
	private static String[] roleNames(Role role) {
		return role.includedRoles().stream().map(Role::name).toArray(String[]::new);
	}
}
