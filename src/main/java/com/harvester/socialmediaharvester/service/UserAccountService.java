package com.harvester.socialmediaharvester.service;

import java.time.Clock;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.exception.EmailAlreadyInUseException;
import com.harvester.socialmediaharvester.exception.SignedInAccountNotFoundException;
import com.harvester.socialmediaharvester.exception.UserAccountNotFoundException;
import com.harvester.socialmediaharvester.exception.UsernameAlreadyInUseException;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.UserAccount;
import com.harvester.socialmediaharvester.repository.UserAccountRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * The only class touching our team's sign-in accounts: emails trimmed, stored as typed and matched in any case;
 * passwords stored only as a hash; a disabled account can't sign in and its open sessions end.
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
	 * Creates an account created now; a taken email or username in any case fails with the matching AlreadyInUse
	 * exception. The database's unique indexes decide, so racing creations are safe.
	 */
	public Mono<UserAccount> create(String email, String username, String password, Role role) {
		String trimmedEmail = email.trim();
		return hash(password)
				.map(hash -> new UserAccount(null, trimmedEmail, username, hash, role, clock.instant(), false))
				.flatMap(accounts::save)
				.onErrorResume(DuplicateKeyException.class, duplicate -> emailOrUsernameTaken(trimmedEmail, username,
						duplicate));
	}

	/** After a unique index refused a new account: the email if it is taken, else the username. */
	private Mono<UserAccount> emailOrUsernameTaken(String email, String username, DuplicateKeyException duplicate) {
		return accounts.existsByEmailIgnoringCase(email)
				.flatMap(emailTaken -> emailTaken
						? Mono.error(new EmailAlreadyInUseException(duplicate))
						: usernameTaken(username, null, duplicate));
	}

	/**
	 * After a unique index refused a write: {@link UsernameAlreadyInUseException} when an account other than
	 * {@code ownId} (none on creation) has this username in any capitals, else the refusal itself.
	 */
	private Mono<UserAccount> usernameTaken(String username, Long ownId, DuplicateKeyException duplicate) {
		Mono<Boolean> taken = ownId == null
				? accounts.existsByUsernameIgnoringCase(username)
				: accounts.existsByUsernameIgnoringCaseAndIdNot(username, ownId);
		return taken.flatMap(isTaken -> Mono.error(isTaken
				? new UsernameAlreadyInUseException(username, duplicate)
				: duplicate));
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

	/**
	 * Changes only the username, so signing in doesn't change. A username another account has in any capitals fails
	 * with {@link UsernameAlreadyInUseException}; an unknown id with {@link UserAccountNotFoundException}.
	 */
	public Mono<UserAccount> rename(long id, String username) {
		return findById(id).map(account -> account.withUsername(username))
				.flatMap(accounts::save)
				.onErrorResume(DuplicateKeyException.class, duplicate -> usernameTaken(username, id, duplicate));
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
