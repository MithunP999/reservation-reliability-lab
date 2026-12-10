package io.github.mithunp999.reservationlab.flakylab;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;

/**
 * Case 5, unordered SQL, fixed with ORDER BY. The report is a list a person reads, oldest booking first, so the order
 * is part of its contract: an order-insensitive assertion would pass and hide the missing ORDER BY. {@code b.id}
 * breaks ties, because two bookings can share a {@code created_at}.
 */
@Feature("Flaky-test lab")
@DisplayName("Flaky lab, fixed: unordered SQL")
class PaymentAttemptsOrderFixedTest extends ApiTestBase {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";

	/** Test-only report: payment attempts per booking of one event, oldest booking first. */
	private static final String ATTEMPTS_PER_BOOKING = """
			SELECT b.id, count(k.idempotency_key) AS attempts
			FROM bookings b LEFT JOIN idempotency_keys k ON k.booking_id = b.id
			WHERE b.event_id = :eventId
			GROUP BY b.id, b.created_at
			ORDER BY b.created_at, b.id""";

	@Test
	@DisplayName("Payment attempts per booking come back in booking order (ORDER BY created_at, id)")
	void attemptsPerBookingInBookingOrder() {
		List<String> created = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			String id = createHeld();
			pay(id, VALID).then().statusCode(201);
			created.add(id);
			clock.advance(Duration.ofMinutes(1));
		}

		List<String> listed = jdbc.sql(ATTEMPTS_PER_BOOKING).param("eventId", "evt-1")
				.query((rs, rowNum) -> rs.getString("id")).list();

		assertThat(listed).containsExactlyElementsOf(created);
	}
}
