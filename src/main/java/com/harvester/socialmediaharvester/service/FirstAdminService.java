package com.harvester.socialmediaharvester.service;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.exception.EmailAlreadyInUseException;
import com.harvester.socialmediaharvester.exception.UsernameAlreadyInUseException;
import com.harvester.socialmediaharvester.model.Role;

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
				.onErrorResume(FirstAdminService::isAlreadySeeded, alreadySeeded -> {
					log.info("The first Admin was already created by another instance; nothing to seed");
					return Mono.empty();
				});
	}

	private static boolean isAlreadySeeded(Throwable error) {
		return error instanceof EmailAlreadyInUseException || error instanceof UsernameAlreadyInUseException;
	}

	/** {@link FirstAdminProperties} has checked the format of what is set; here only presence is checked. */
	private Mono<Void> createAdmin() {
		List<String> missing = new ArrayList<>();
		if (!StringUtils.hasText(firstAdmin.email())) {
			missing.add("HARVESTER_FIRST_ADMIN_EMAIL (" + FirstAdminProperties.PREFIX + ".email)");
		}
		if (!StringUtils.hasText(firstAdmin.username())) {
			missing.add("HARVESTER_FIRST_ADMIN_USERNAME (" + FirstAdminProperties.PREFIX + ".username)");
		}
		if (firstAdmin.password() == null || !StringUtils.hasText(firstAdmin.password().reveal())) {
			missing.add("HARVESTER_FIRST_ADMIN_PASSWORD (" + FirstAdminProperties.PREFIX + ".password)");
		}
		if (!missing.isEmpty()) {
			return Mono.error(new IllegalStateException("The database has no user accounts, so the first Admin "
					+ "must be created, but these settings are missing: " + String.join(", ", missing) + "."));
		}
		return accounts.create(firstAdmin.email(), firstAdmin.username(), firstAdmin.password().reveal(), Role.ADMIN)
				.then();
	}
}
