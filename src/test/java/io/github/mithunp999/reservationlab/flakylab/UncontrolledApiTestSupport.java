package io.github.mithunp999.reservationlab.flakylab;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import io.github.mithunp999.reservationlab.support.PostgresTestSupport;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;

/**
 * What the flaky tests get wrong, on purpose: the app runs on the real system clock (no MutableClock) and nothing is
 * cleaned up between tests. It shares the suite's Postgres. Only *FlakyTest classes use this; the fixed versions use
 * ApiTestBase.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = PostgresTestSupport.POOL_SIZE)
abstract class UncontrolledApiTestSupport {

	@LocalServerPort
	int port;

	@DynamicPropertySource
	static void sharedPostgres(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", PostgresTestSupport.POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", PostgresTestSupport.POSTGRES::getUsername);
		registry.add("spring.datasource.password", PostgresTestSupport.POSTGRES::getPassword);
	}

	@BeforeEach
	void pointRestAssuredHere() {
		RestAssured.port = port;
	}

	protected String createHeld() {
		return given().contentType(ContentType.JSON)
				.body(Map.of("eventId", "evt-1", "seats", 2, "customerEmail", "a@example.test"))
				.post("/bookings").then().statusCode(201).extract().path("id");
	}

	protected void assertStatus(String bookingId, String status) {
		given().get("/bookings/{id}", bookingId).then().statusCode(200).body("status", equalTo(status));
	}
}
