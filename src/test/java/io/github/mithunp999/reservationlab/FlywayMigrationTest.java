package io.github.mithunp999.reservationlab;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.mithunp999.reservationlab.support.PostgresTestSupport;
import io.qameta.allure.Feature;

@Feature("Persistence")
@DisplayName("Flyway migration")
@SpringBootTest
class FlywayMigrationTest extends PostgresTestSupport {

	@Test
	@DisplayName("Migrates an empty database, and a second run has nothing to do")
	void migratesAnEmptyDatabase() {
		jdbc.sql("DROP DATABASE IF EXISTS flyway_empty").update();
		jdbc.sql("CREATE DATABASE flyway_empty").update();
		String url = "jdbc:postgresql://%s:%d/flyway_empty".formatted(POSTGRES.getHost(),
				POSTGRES.getMappedPort(5432));
		Flyway flyway = Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()).load();

		assertThat(flyway.migrate().migrationsExecuted).isPositive();

		assertThat(JdbcClient.create(flyway.getConfiguration().getDataSource())
				.sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'")
				.query(String.class).list()).contains("bookings", "idempotency_keys", "processed_events");
		assertThat(flyway.migrate().migrationsExecuted).isZero();
	}
}
