package com.harvester.socialmediaharvester.repository;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.AuthorizationBadge;
import com.harvester.socialmediaharvester.model.AuthorizationState;
import com.harvester.socialmediaharvester.model.BrandPlatformCount;
import com.harvester.socialmediaharvester.model.HandleInBrand;
import com.harvester.socialmediaharvester.model.HandleStatus;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The read-only lists of Handles: with their Brand, and counted per Brand and Platform. Rows are mapped here by hand,
 * because Spring Data's DTO projections read class files on first use, which BlockHound rejects on the event loop.
 */
@Repository
public class HandleListRepository {

	private static final String HANDLES_IN_BRANDS = """
			SELECT h.id, h.brand_id, b.name AS brand_name, h.platform_key, h.platform_account_id, h.name, h.status,
			       EXISTS (SELECT 1 FROM handle_authorization a WHERE a.handle_id = h.id AND a.state = 'ACTIVE')
			           AS authorized,
			       (SELECT a.state FROM handle_authorization a WHERE a.handle_id = h.id
			        ORDER BY a.granted_at DESC, a.id DESC LIMIT 1) AS latest_authorization_state
			FROM handle h JOIN brand b ON b.id = h.brand_id
			WHERE h.status <> 'REMOVED'
			""";

	private final DatabaseClient database;

	public HandleListRepository(DatabaseClient database) {
		this.database = database;
	}

	public Mono<HandleInBrand> findInBrand(long handleId) {
		return database.sql(HANDLES_IN_BRANDS + " AND h.id = :id")
				.bind("id", handleId)
				.map(HandleListRepository::handleInBrand)
				.one();
	}

	/** Every Handle not removed, by Brand, Platform and name. */
	public Flux<HandleInBrand> findAll() {
		return database.sql(HANDLES_IN_BRANDS + " ORDER BY lower(b.name), h.platform_key, lower(h.name), h.id")
				.map(HandleListRepository::handleInBrand)
				.all();
	}

	/** The Brand's Handles not removed, by Platform and name. */
	public Flux<HandleInBrand> findAllOfBrand(long brandId) {
		return database.sql(HANDLES_IN_BRANDS
				+ " AND h.brand_id = :brandId ORDER BY h.platform_key, lower(h.name), h.id")
				.bind("brandId", brandId)
				.map(HandleListRepository::handleInBrand)
				.all();
	}

	/**
	 * Authorized Handles are those with an Active Authorization; a Handle needs a reconnect, or was revoked, when its
	 * latest Authorization is Expired, or Revoked, as the Handle tables' badges read it.
	 */
	public Flux<BrandPlatformCount> countPerBrandAndPlatform() {
		return database.sql("""
				SELECT h.brand_id, h.platform_key, count(*) AS handles,
				       count(*) FILTER (WHERE EXISTS (SELECT 1 FROM handle_authorization a
				                                      WHERE a.handle_id = h.id AND a.state = 'ACTIVE')) AS authorized,
				       count(*) FILTER (WHERE h.status = 'STOPPED') AS stopped,
				       count(*) FILTER (WHERE latest.state = 'EXPIRED') AS needs_reconnect,
				       count(*) FILTER (WHERE latest.state = 'REVOKED') AS revoked
				FROM handle h
				LEFT JOIN LATERAL (SELECT a.state FROM handle_authorization a WHERE a.handle_id = h.id
				                   ORDER BY a.granted_at DESC, a.id DESC LIMIT 1) latest ON true
				WHERE h.status <> 'REMOVED'
				GROUP BY h.brand_id, h.platform_key
				ORDER BY h.brand_id, h.platform_key
				""")
				.map(row -> new BrandPlatformCount(longOf(row, "brand_id"), row.get("platform_key", String.class),
						longOf(row, "handles"), longOf(row, "authorized"), longOf(row, "stopped"),
						longOf(row, "needs_reconnect"), longOf(row, "revoked")))
				.all();
	}

	private static HandleInBrand handleInBrand(Readable row) {
		return new HandleInBrand(longOf(row, "id"), longOf(row, "brand_id"), row.get("brand_name", String.class),
				row.get("platform_key", String.class), row.get("platform_account_id", String.class),
				row.get("name", String.class), HandleStatus.valueOf(row.get("status", String.class)),
				Boolean.TRUE.equals(row.get("authorized", Boolean.class)),
				AuthorizationBadge.ofLatest(stateOf(row.get("latest_authorization_state", String.class))));
	}

	private static AuthorizationState stateOf(String state) {
		return state == null ? null : AuthorizationState.valueOf(state);
	}

	private static long longOf(Readable row, String column) {
		return row.get(column, Number.class).longValue();
	}
}
