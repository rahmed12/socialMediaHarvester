package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.time.OffsetDateTime;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.ConnectLinkOfBrand;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;

/** Connect Links with their Brand's name, newest first; mapped by hand like {@link HandleListRepository}. */
@Repository
public class ConnectLinkListRepository {

	private static final String LINKS = """
			SELECT l.id, l.token, l.brand_id, l.created_at, l.expires_at, l.cancelled_at, b.name AS brand_name
			FROM connect_link l JOIN brand b ON b.id = l.brand_id
			""";

	private static final String NEWEST_FIRST = " ORDER BY l.created_at DESC, l.id DESC";

	private final DatabaseClient database;

	public ConnectLinkListRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Every Connect Link, of every Brand. */
	public Flux<ConnectLinkOfBrand> findAll() {
		return database.sql(LINKS + NEWEST_FIRST)
				.map(ConnectLinkListRepository::linkOfBrand)
				.all();
	}

	private static ConnectLinkOfBrand linkOfBrand(Readable row) {
		return new ConnectLinkOfBrand(new ConnectLink(row.get("id", Long.class), row.get("token", String.class),
				row.get("brand_id", Long.class), instantOf(row, "created_at"), instantOf(row, "expires_at"),
				instantOf(row, "cancelled_at")), row.get("brand_name", String.class));
	}

	private static Instant instantOf(Readable row, String column) {
		OffsetDateTime value = row.get(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}
}
