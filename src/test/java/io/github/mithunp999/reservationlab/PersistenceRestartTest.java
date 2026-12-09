package io.github.mithunp999.reservationlab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.github.mithunp999.reservationlab.support.FakePaymentGateway;
import io.github.mithunp999.reservationlab.support.TestClockConfig;
import io.github.mithunp999.reservationlab.support.TestGatewayConfig;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import io.restassured.RestAssured;
import io.restassured.response.Response;

/** Starts and stops its own app instances; only the database is shared between them. */
@Feature("Persistence")
@DisplayName("Restart against the same database")
class PersistenceRestartTest extends ApiTestBase {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";

	@Test
	@Story("Restart")
	@DisplayName("After a restart: bookings keep their status, the key replays, the event is a duplicate, no new charge")
	void stateSurvivesRestart() {
		String held;
		String paid;
		byte[] succeeded;
		Response first;
		try (var app = startApp()) {
			held = createHeld();
			paid = createHeld();
			first = pay(paid, VALID, "key-1");
			first.then().statusCode(201);
			succeeded = event("evt-1", paid, first.path("paymentId"), "SUCCEEDED");
			signedCallback(succeeded).then().statusCode(200).body("result", equalTo("APPLIED"));
		}

		try (var app = startApp()) {
			assertStatus(held, "HELD");
			assertStatus(paid, "CONFIRMED");

			Response replay = pay(paid, VALID, "key-1");
			replay.then().statusCode(201).header("Idempotent-Replayed", equalTo("true"));
			assertThat(replay.asString()).isEqualTo(first.asString());
			signedCallback(succeeded).then().statusCode(200).body("result", equalTo("DUPLICATE"));
			assertThat(app.getBean(FakePaymentGateway.class).calls()).isEmpty();
		}

		var row = jdbc.sql("SELECT amount_minor, currency, gateway_ref FROM bookings WHERE id = ?::uuid").param(paid)
				.query().singleRow();
		assertThat(row).containsEntry("amount_minor", 150000L).containsEntry("currency", "INR")
				.containsEntry("gateway_ref", "gw-1");
	}

	/** Points REST Assured at the new instance; the next test's setup points it back. */
	private static ConfigurableApplicationContext startApp() {
		var app = new SpringApplicationBuilder(ReservationLabApplication.class, TestClockConfig.class,
				TestGatewayConfig.class).run("--server.port=0", "--" + POOL_SIZE,
						"--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
						"--spring.datasource.username=" + POSTGRES.getUsername(),
						"--spring.datasource.password=" + POSTGRES.getPassword());
		RestAssured.port = app.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
		return app;
	}
}
