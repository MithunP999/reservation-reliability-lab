package io.github.mithunp999.reservationlab.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One Postgres for the whole test run, with empty tables before each test. A static field and not a bean: Boot stops
 * container beans when their context closes, and every cached context shares this one. Testcontainers removes it when
 * the JVM exits.
 */
// Each cached context has its own pool, so keep them small: Postgres allows 100 connections in total.
@TestPropertySource(properties = PostgresTestSupport.POOL_SIZE)
public abstract class PostgresTestSupport {

	public static final String POOL_SIZE = "spring.datasource.hikari.maximum-pool-size=5";

	@ServiceConnection
	protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

	static {
		POSTGRES.start();
	}

	@Autowired
	protected JdbcClient jdbc;

	@BeforeEach
	void emptyTables() {
		jdbc.sql("TRUNCATE bookings, idempotency_keys, processed_events").update();
	}
}
