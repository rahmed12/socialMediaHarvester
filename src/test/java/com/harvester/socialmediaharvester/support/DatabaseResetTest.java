package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.support.DatabaseReset.ForeignKey;

/** The reset empties a table only once no other table still refers to it, whatever order the catalog gives. */
class DatabaseResetTest {

	@Test
	void childrenAreEmptiedBeforeTheTablesTheyReference() {
		String statements = DatabaseReset.resetStatements(List.of("brand", "handle", "post"),
				List.of(new ForeignKey("handle", "brand"), new ForeignKey("post", "handle")),
				List.of("setval('brand_id_seq', 1, false)"));

		assertThat(statements).isEqualTo("DELETE FROM post; DELETE FROM handle; DELETE FROM brand; "
				+ "SELECT setval('brand_id_seq', 1, false)");
	}

	@Test
	void aTableReferencingItselfIsDeletedFrom() {
		String statements = DatabaseReset.resetStatements(List.of("comment"),
				List.of(new ForeignKey("comment", "comment")), List.of());

		assertThat(statements).isEqualTo("DELETE FROM comment");
	}

	@Test
	void tablesInACycleAreTruncatedAfterTheRest() {
		String statements = DatabaseReset.resetStatements(List.of("a", "b", "c"),
				List.of(new ForeignKey("a", "b"), new ForeignKey("b", "a"), new ForeignKey("c", "a")), List.of());

		assertThat(statements).isEqualTo("DELETE FROM c; TRUNCATE a, b CASCADE");
	}
}
