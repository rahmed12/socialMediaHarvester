package com.harvester.socialmediaharvester.controller;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/** {@code /api/brands}: Admins add, rename and remove Brands; every role sees them. */
@AppTest
class BrandControllerTest {

	@Autowired
	SignIn signIn;

	@ParameterizedTest
	@EnumSource(Role.class)
	void everyRoleSeesTheBrandsAnAdminAdded(Role role) {
		long nba = addBrand(admin(), "NBA");
		addBrand(admin(), "adidas");

		signIn.asA(role).get().uri("/api/brands").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].name").isEqualTo("adidas")
				.jsonPath("$[1].id").isEqualTo(nba)
				.jsonPath("$[1].name").isEqualTo("NBA")
				.jsonPath("$[1].platforms.length()").isEqualTo(0);
	}

	@Test
	void anAdminRenamesABrand() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "N.B.A.");

		admin.put().uri("/api/brands/{id}/name", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "NBA")).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.name").isEqualTo("NBA");

		admin.get().uri("/api/brands/{id}", brand).exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.name").isEqualTo("NBA");
	}

	@Test
	void aBrandNameInUseInAnyCaseIsRefused() {
		WebTestClient admin = admin();
		addBrand(admin, "NBA");

		admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", " nba ")).exchange()
				.expectStatus().isEqualTo(409)
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("A Brand with this name already exists");
	}

	@Test
	void aBlankBrandNameIsRefused() {
		admin().post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "  ")).exchange()
				.expectStatus().isBadRequest();
	}

	@Test
	void aRemovedBrandIsGoneAndItsNameFreeAgain() {
		WebTestClient admin = admin();
		long brand = addBrand(admin, "NBA");

		admin.delete().uri("/api/brands/{id}", brand).exchange().expectStatus().isNoContent();

		admin.get().uri("/api/brands/{id}", brand).exchange().expectStatus().isNotFound();
		admin.get().uri("/api/brands").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
		addBrand(admin, "NBA");
	}

	@Test
	void anUnknownBrandIsNotFound() {
		admin().put().uri("/api/brands/{id}/name", 999).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "NBA")).exchange()
				.expectStatus().isNotFound()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "VIEWER", "OPERATOR" })
	void onlyAdminsChangeBrands(Role role) {
		long brand = addBrand(admin(), "NBA");
		WebTestClient member = signIn.asA(role).mutateWith(csrf());

		member.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "adidas")).exchange()
				.expectStatus().isForbidden();
		member.put().uri("/api/brands/{id}/name", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "adidas")).exchange()
				.expectStatus().isForbidden();
		member.delete().uri("/api/brands/{id}", brand).exchange()
				.expectStatus().isForbidden();
		member.get().uri("/api/brands/{id}", brand).exchange()
				.expectStatus().isOk();
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin().mutateWith(csrf());
	}

	static long addBrand(WebTestClient admin, String name) {
		Map<?, ?> brand = admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) brand.get("id")).longValue();
	}
}
