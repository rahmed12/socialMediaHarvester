package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.support.Brands.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/** Admins create Connect Links for a Brand on its Connect Links tab, valid about an hour, and can cancel them. */
@AppTest
class ConnectLinkControllerTest {

	@Autowired
	SignIn signIn;

	@Autowired
	TestClock clock;

	@Autowired
	WebTestClient client;

	@Test
	void anAdminCreatesAConnectLinkValidForAboutOneHour() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");

		admin.post().uri("/api/brands/{id}/connect-links", brand).exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.brandId").isEqualTo(brand)
				.jsonPath("$.path").value(path -> assertThat((String) path).matches("/connect/[A-Za-z0-9_-]{40,}"))
				.jsonPath("$.createdAt").isEqualTo("2026-01-01T00:00:00Z")
				.jsonPath("$.expiresAt").isEqualTo("2026-01-01T01:00:00Z")
				.jsonPath("$.state").isEqualTo("USABLE");
	}

	@Test
	void theConnectLinksTabListsTheBrandsLinksNewestFirstWithTheirState() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		long older = createLink(admin, brand);
		clock.advance(Duration.ofMinutes(30));
		long cancelled = createLink(admin, brand);
		admin.delete().uri("/api/connect-links/{id}", cancelled).exchange().expectStatus().isNoContent();
		clock.advance(Duration.ofMinutes(31));
		long usable = createLink(admin, brand);

		admin.get().uri("/api/brands/{id}/connect-links", brand).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[0].id").isEqualTo(usable)
				.jsonPath("$[0].state").isEqualTo("USABLE")
				.jsonPath("$[1].id").isEqualTo(cancelled)
				.jsonPath("$[1].state").isEqualTo("CANCELLED")
				.jsonPath("$[2].id").isEqualTo(older)
				.jsonPath("$[2].state").isEqualTo("EXPIRED");
	}

	@Test
	void aLinkStillOpensForSeveralPlatformLoginsWithinTheHour() {
		WebTestClient admin = admin();
		String path = (String) createLinkBody(admin, addBrand(admin, "NBA")).get("path");

		client.get().uri("/api" + path).exchange().expectStatus().isOk();
		clock.advance(Duration.ofMinutes(59));
		client.get().uri("/api" + path).exchange().expectStatus().isOk();
	}

	@Test
	void aCancelledLinkNoLongerOpens() {
		WebTestClient admin = admin();
		Map<?, ?> link = createLinkBody(admin, addBrand(admin, "NBA"));
		admin.delete().uri("/api/connect-links/{id}", link.get("id")).exchange().expectStatus().isNoContent();

		client.get().uri("/api" + link.get("path")).exchange()
				.expectStatus().isNotFound()
				.expectBody().jsonPath("$.detail").value(detail -> assertThat((String) detail)
						.contains("This Connect Link has expired or was cancelled"));
	}

	@Test
	void anExpiredLinkNoLongerOpens() {
		WebTestClient admin = admin();
		Map<?, ?> link = createLinkBody(admin, addBrand(admin, "NBA"));
		clock.advance(Duration.ofMinutes(60));

		client.get().uri("/api" + link.get("path")).exchange().expectStatus().isNotFound();
	}

	@Test
	void cancellingAnUnknownLinkIsNotFound() {
		admin().delete().uri("/api/connect-links/{id}", 999).exchange().expectStatus().isNotFound();
	}

	@Test
	void aLinkForAnUnknownBrandIsNotFound() {
		admin().post().uri("/api/brands/{id}/connect-links", 999).exchange().expectStatus().isNotFound();
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "VIEWER", "OPERATOR" })
	void onlyAdminsSeeCreateOrCancelConnectLinks(Role role) {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");
		long link = createLink(admin, brand);
		WebTestClient member = signIn.asA(role).mutateWith(csrf());

		member.get().uri("/api/brands/{id}/connect-links", brand).exchange().expectStatus().isForbidden();
		member.post().uri("/api/brands/{id}/connect-links", brand).exchange().expectStatus().isForbidden();
		member.delete().uri("/api/connect-links/{id}", link).exchange().expectStatus().isForbidden();
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}

	private static long createLink(WebTestClient admin, long brand) {
		return ((Number) createLinkBody(admin, brand).get("id")).longValue();
	}

	static Map<?, ?> createLinkBody(WebTestClient admin, long brand) {
		return admin.post().uri("/api/brands/{id}/connect-links", brand).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
	}

	static String linkPath(WebTestClient admin, long brand) {
		return (String) createLinkBody(admin, brand).get("path");
	}
}
