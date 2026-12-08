package io.github.mithunp999.reservationlab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** {@code mvnw spring-boot:test-run}: the real app with a throwaway Postgres, no docker compose needed. */
public class TestReservationApplication {

	public static void main(String[] args) {
		SpringApplication.from(ReservationLabApplication::main).with(PostgresConfig.class).run(args);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class PostgresConfig {

		@Bean
		@ServiceConnection
		PostgreSQLContainer postgres() {
			return new PostgreSQLContainer("postgres:17-alpine");
		}
	}
}
