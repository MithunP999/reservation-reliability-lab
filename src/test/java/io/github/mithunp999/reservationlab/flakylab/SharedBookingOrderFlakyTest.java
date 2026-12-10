package io.github.mithunp999.reservationlab.flakylab;

import static io.restassured.RestAssured.given;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import io.qameta.allure.Feature;

/**
 * Case 2, test order. Deliberately flaky: lab only. {@code cancelsTheBooking} uses the booking that
 * {@code createsABooking} left behind, so it passes only when that test happens to run first. A random method order
 * exposes it. Fixed version: {@link SharedBookingOrderFixedTest}.
 */
@Tag("flaky-lab")
@Feature("Flaky-test lab")
@DisplayName("Flaky lab: test order")
@TestMethodOrder(MethodOrderer.Random.class)
class SharedBookingOrderFlakyTest extends UncontrolledApiTestSupport {

	private static String bookingId; // shared between tests: the bug

	@Test
	@DisplayName("Creates a booking")
	void createsABooking() {
		bookingId = createHeld();
		assertStatus(bookingId, "HELD");
	}

	@Test
	@DisplayName("Cancels the booking (the one the other test created)")
	void cancelsTheBooking() {
		given().post("/bookings/{id}/cancel", bookingId).then().statusCode(200);
		assertStatus(bookingId, "CANCELLED");
	}
}
