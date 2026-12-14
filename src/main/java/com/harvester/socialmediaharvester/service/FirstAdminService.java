package com.harvester.socialmediaharvester.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.exception.EmailAlreadyInUseException;
import com.harvester.socialmediaharvester.exception.UsernameAlreadyInUseException;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.Username;

import reactor.core.publisher.Mono;

/** Creates the first Admin from config when the database has no user accounts. */
@Service
public class FirstAdminService {

	private static final Logger log = LoggerFactory.getLogger(FirstAdminService.class);

	private final FirstAdminProperties firstAdmin;
	private final UserAccountService accounts;

	public FirstAdminService(FirstAdminProperties firstAdmin, UserAccountService accounts) {
		this.firstAdmin = firstAdmin;
		this.accounts = accounts;
	}

	/** Blocks once, on the startup thread, so the app is never ready without an Admin: ADR 0012. */
	public void seedIfEmptyAndWait() {
		seedIfEmpty().block(firstAdmin.startupTimeout());
	}

	/** An instance starting alongside may seed first; its Admin then holds the email and username. */
	public Mono<Void> seedIfEmpty() {
		return accounts.hasAnyAccount()
				.filter(any -> !any)
				.flatMap(none -> createAdmin())
				.onErrorResume(alreadySeeded -> alreadySeeded instanceof EmailAlreadyInUseException
						|| alreadySeeded instanceof UsernameAlreadyInUseException, alreadySeeded -> {
					log.info("The first Admin was already created by another instance; nothing to seed");
					return Mono.empty();
				});
	}

	private Mono<Void> createAdmin() {
		if (!StringUtils.hasText(firstAdmin.email()) || firstAdmin.password() == null
				|| !StringUtils.hasText(firstAdmin.password().reveal())) {
			return Mono.error(new IllegalStateException("The database has no user accounts, so the first Admin "
					+ "must be created, but " + FirstAdminProperties.PREFIX + ".email or " + FirstAdminProperties.PREFIX
					+ ".password is missing. Set HARVESTER_FIRST_ADMIN_EMAIL and HARVESTER_FIRST_ADMIN_PASSWORD."));
		}
		if (!Username.isValid(firstAdmin.username())) {
			return Mono.error(new IllegalStateException("The database has no user accounts, so the first Admin "
					+ "must be created, but " + FirstAdminProperties.PREFIX + ".username is missing or not a valid "
					+ "username (" + Username.RULES + "). Set HARVESTER_FIRST_ADMIN_USERNAME."));
		}
		return accounts.create(firstAdmin.email(), firstAdmin.username(), firstAdmin.password().reveal(), Role.ADMIN)
				.then();
	}
}
