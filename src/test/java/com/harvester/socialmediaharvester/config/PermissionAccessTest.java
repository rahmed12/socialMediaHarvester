package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.EnumMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Permission;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/**
 * Each Permission's role is the one the server checks on the data it guards, so what {@code /api/me} tells the
 * frontend a role may use is what the API lets that role do.
 */
@AppTest
class PermissionAccessTest {

	/** A call each permission guards; an id of 0 names nothing, so a call let through changes nothing. */
	private static final Map<Permission, Call> GUARDED = new EnumMap<>(Map.ofEntries(
			Map.entry(Permission.READ_DATA, new Call(HttpMethod.GET, "/api/brands")),
			Map.entry(Permission.WORK_ALERTS, new Call(HttpMethod.GET, "/api/alerts")),
			Map.entry(Permission.SEE_RATE_LIMITS, new Call(HttpMethod.GET, "/api/rate-limits")),
			Map.entry(Permission.SEE_COLLECTION_RUNS, new Call(HttpMethod.GET, "/api/collection-runs")),
			Map.entry(Permission.START_RUNS, new Call(HttpMethod.POST, "/api/handles/0/restart")),
			Map.entry(Permission.MANAGE_BRANDS_AND_HANDLES, new Call(HttpMethod.DELETE, "/api/brands/0")),
			Map.entry(Permission.MANAGE_AUTHORIZATIONS, new Call(HttpMethod.GET, "/api/authorizations")),
			Map.entry(Permission.MANAGE_PURGES, new Call(HttpMethod.GET, "/api/deletion-log")),
			Map.entry(Permission.MANAGE_USERS, new Call(HttpMethod.GET, "/api/users")),
			Map.entry(Permission.SEE_RAW_PAYLOADS, new Call(HttpMethod.GET, "/api/posts/0/raw-payload")),
			Map.entry(Permission.USE_ACTUATOR, new Call(HttpMethod.GET, "/actuator"))));

	@Autowired
	SignIn signIn;

	@Test
	void everyPermissionNamesACallItGuards() {
		assertThat(GUARDED).containsOnlyKeys(Permission.values());
	}

	@ParameterizedTest
	@EnumSource(Role.class)
	void aRoleIsRefusedExactlyTheCallsOfThePermissionsItLacks(Role role) {
		WebTestClient member = signIn.asA(role).mutateWith(csrf());

		GUARDED.forEach((permission, call) -> {
			HttpStatus status = HttpStatus.valueOf(member.method(call.method()).uri(call.uri()).exchange()
					.returnResult(Void.class).getStatus().value());
			if (Permission.of(role).contains(permission)) {
				assertThat(status).as("%s with %s", call, permission).isNotEqualTo(HttpStatus.FORBIDDEN);
			} else {
				assertThat(status).as("%s without %s", call, permission).isEqualTo(HttpStatus.FORBIDDEN);
			}
		});
	}

	private record Call(HttpMethod method, String uri) {
	}
}
