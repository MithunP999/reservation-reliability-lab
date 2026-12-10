package io.github.mithunp999.reservationlab.flakylab;

import static io.restassured.RestAssured.given;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;

/**
 * Case 2, test order, fixed: each test creates its own booking, and the base class empties the tables before each
 * test. The random order stays, to show the order no longer matters.
 */
@Feature("Flaky-test lab")
@DisplayName("Flaky lab, fixed: test order")
@TestMethodOrder(MethodOrderer.Random.class)
class SharedBookingOrderFixedTest extends ApiTestBase {

	@Test
	@DisplayName("Creates a booking")
	void createsABooking() {
		String id = createHeld();

		assertStatus(id, "HELD");
	}

	@Test
	@DisplayName("Cancels a booking it created itself")
	void cancelsABooking() {
		String id = createHeld();

		given().post("/bookings/{id}/cancel", id).then().statusCode(200);

		assertStatus(id, "CANCELLED");
	}
}
