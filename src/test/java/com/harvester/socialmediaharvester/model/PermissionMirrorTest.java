package com.harvester.socialmediaharvester.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** The frontend's Permission type names what /api/me sends, so it lists every Permission, in the same order. */
class PermissionMirrorTest {

	private static final Path FRONTEND_PERMISSIONS = Path.of("frontend/src/permissions.ts");

	private static final Pattern PERMISSION_TYPE = Pattern.compile("export type Permission =([^;]*?)(?:\\n\\S|$)",
			Pattern.DOTALL);

	private static final Pattern QUOTED_NAME = Pattern.compile("'([A-Z_]+)'");

	@Test
	void theFrontendListsEveryPermissionAndNoOther() throws IOException {
		assertThat(frontendPermissions())
				.containsExactlyElementsOf(Arrays.stream(Permission.values()).map(Permission::name).toList());
	}

	private static List<String> frontendPermissions() throws IOException {
		Matcher type = PERMISSION_TYPE.matcher(Files.readString(FRONTEND_PERMISSIONS));
		assertThat(type.find()).as("%s declares `export type Permission =`", FRONTEND_PERMISSIONS).isTrue();
		return QUOTED_NAME.matcher(type.group(1)).results().map(name -> name.group(1)).toList();
	}
}
