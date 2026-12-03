package com.harvester.socialmediaharvester.service;

import java.time.Clock;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.exception.EmailAlreadyInUseException;
import com.harvester.socialmediaharvester.exception.SignedInAccountNotFoundException;
import com.harvester.socialmediaharvester.exception.UserAccountNotFoundException;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.UserAccount;
import com.harvester.socialmediaharvester.repository.UserAccountRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * The people on our team who sign in, and the rules every account follows: emails are trimmed,
 * stored as typed and matched in any case; passwords are stored only as a hash; a disabled account
 * can't sign in and its open sessions end. The only class that reads or writes user accounts.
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
		return hash(password)
				.map(hash -> new UserAccount(null, email.trim(), hash, role, clock.instant(), false))
				.flatMap(accounts::save)
				.onErrorMap(DuplicateKeyException.class, EmailAlreadyInUseException::new);
	}

	/** Every account, oldest first, disabled ones included. */
	public Flux<UserAccount> findAll() {
		return accounts.findAllByOrderByIdAsc();
	}

	/** The emails of the Admins whose accounts aren't disabled. */
	public Flux<String> adminEmails() {
		return accounts.findAllByOrderByIdAsc()
				.filter(account -> account.role() == Role.ADMIN && !account.disabled())
				.map(UserAccount::email);
	}

	/** Fails with {@link UserAccountNotFoundException} when no account has this id. */
	public Mono<UserAccount> changeRole(long id, Role role) {
		return findById(id).map(account -> account.withRole(role)).flatMap(accounts::save);
	}

	/** Replaces the password with a temporary one the Admin hands over. */
	public Mono<Void> resetPassword(long id, String temporaryPassword) {
		return findById(id)
				.zipWith(hash(temporaryPassword), UserAccount::withPasswordHash)
				.flatMap(accounts::save)
				.then();
	}

	/** The account stays, so past actions stay attributable, but it can no longer sign in. */
	public Mono<UserAccount> disable(long id) {
		return findById(id).map(UserAccount::asDisabled).flatMap(accounts::save);
	}

	private Mono<UserAccount> findById(long id) {
		return accounts.findById(id).switchIfEmpty(Mono.error(() -> new UserAccountNotFoundException(id)));
	}

	private Mono<String> hash(String password) {
		// Hashing is slow on purpose, so it stays off the event loop.
		return Mono.fromCallable(() -> passwordEncoder.encode(password)).subscribeOn(Schedulers.boundedElastic());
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
	 * {@link SignedInAccountNotFoundException} when it has gone or been disabled since they signed in.
	 */
	public Mono<UserAccount> findSignedIn(String email) {
		return findByEmail(email)
				.filter(account -> !account.disabled())
				.switchIfEmpty(Mono.error(SignedInAccountNotFoundException::new));
	}
}
