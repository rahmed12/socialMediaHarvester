package com.harvester.socialmediaharvester.service;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.UserAccount;
import com.harvester.socialmediaharvester.repository.UserAccountRepository;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class FirstAdminService {

	private static final Logger log = LoggerFactory.getLogger(FirstAdminService.class);

	private final FirstAdminProperties firstAdmin;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;
	private final UserAccountRepository accounts;

	public FirstAdminService(FirstAdminProperties firstAdmin, PasswordEncoder passwordEncoder, Clock clock,
			UserAccountRepository accounts) {
		this.firstAdmin = firstAdmin;
		this.passwordEncoder = passwordEncoder;
		this.clock = clock;
		this.accounts = accounts;
	}

	/** Blocks once, on the startup thread, so the app is never ready without an Admin: ADR 0012. */
	public void seedIfEmptyAndWait() {
		seedIfEmpty().block(firstAdmin.startupTimeout());
	}

	/** An instance starting alongside may seed first; the unique email index then refuses this save. */
	public Mono<Void> seedIfEmpty() {
		return accounts.count()
				.filter(count -> count == 0)
				.flatMap(none -> newAdmin())
				.flatMap(accounts::save)
				.then()
				.onErrorResume(DuplicateKeyException.class, duplicate -> {
					log.info("The first Admin was already created by another instance; nothing to seed");
					return Mono.empty();
				});
	}

	private Mono<UserAccount> newAdmin() {
		if (!StringUtils.hasText(firstAdmin.email()) || !StringUtils.hasText(firstAdmin.password())) {
			return Mono.error(new IllegalStateException("The database has no user accounts, so the first Admin "
					+ "must be created, but " + FirstAdminProperties.PREFIX + ".email or " + FirstAdminProperties.PREFIX
					+ ".password is missing. Set HARVESTER_FIRST_ADMIN_EMAIL and HARVESTER_FIRST_ADMIN_PASSWORD."));
		}
		// Hashing is slow on purpose, so it stays off the event loop.
		return Mono.fromCallable(() -> new UserAccount(null, firstAdmin.email().trim(),
				passwordEncoder.encode(firstAdmin.password()), Role.ADMIN, clock.instant()))
				.subscribeOn(Schedulers.boundedElastic());
	}
}
