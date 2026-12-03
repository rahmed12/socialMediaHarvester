package com.harvester.socialmediaharvester.service;

import java.time.Clock;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.exception.EmailAlreadyInUseException;
import com.harvester.socialmediaharvester.exception.SignedInAccountNotFoundException;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.UserAccount;
import com.harvester.socialmediaharvester.repository.UserAccountRepository;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * The people on our team who sign in, and the rules every account follows: emails are trimmed,
 * stored as typed and matched in any case; passwords are stored only as a hash. The only class
 * that reads or writes user accounts.
 */
@Service
public class UserAccountService {

	private final UserAccountRepository accounts;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;

	public UserAccountService(UserAccountRepository accounts, PasswordEncoder passwordEncoder, Clock clock) {
		this.accounts = accounts;
		this.passwordEncoder = passwordEncoder;
		this.clock = clock;
	}

	/**
	 * Creates an account created now. Fails with {@link EmailAlreadyInUseException} when an account
	 * has this email in any case; the database's unique index decides, so racing creations are safe.
	 */
	public Mono<UserAccount> create(String email, String password, Role role) {
		// Hashing is slow on purpose, so it stays off the event loop.
		return Mono.fromCallable(() -> new UserAccount(null, email.trim(), passwordEncoder.encode(password), role,
				clock.instant()))
				.subscribeOn(Schedulers.boundedElastic())
				.flatMap(accounts::save)
				.onErrorMap(DuplicateKeyException.class, EmailAlreadyInUseException::new);
	}

	public Mono<Boolean> hasAnyAccount() {
		return accounts.count().map(count -> count > 0);
	}

	/** The account with this email, ignoring surrounding spaces and case, or empty. */
	public Mono<UserAccount> findByEmail(String email) {
		if (email == null) {
			return Mono.empty();
		}
		return accounts.findByEmailIgnoringCase(email.trim());
	}

	/**
	 * The account of the person signed in with this email. Fails with
	 * {@link SignedInAccountNotFoundException} when it has gone since they signed in.
	 */
	public Mono<UserAccount> findSignedIn(String email) {
		return findByEmail(email).switchIfEmpty(Mono.error(SignedInAccountNotFoundException::new));
	}
}
