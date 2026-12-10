package io.github.mithunp999.reservationlab.flakylab;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Tag;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;

/**
 * Case 5, unordered SQL. Deliberately flaky: lab only. A report query without ORDER BY: Postgres returns the grouped
 * rows in whatever order the aggregate produces (hash or sort on the random UUIDs), so creation order comes out about
 * one time in six. Fixed version: {@link PaymentAttemptsOrderFixedTest}.
 */
@Tag("flaky-lab")
@Feature("Flaky-test lab")
@DisplayName("Flaky lab: unordered SQL")
class PaymentAttemptsOrderFlakyTest extends ApiTestBase {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";

	/** Test-only report: payment attempts per booking of one event. No ORDER BY: the bug. */
	private static final String ATTEMPTS_PER_BOOKING = """
			SELECT b.id, count(k.idempotency_key) AS attempts
			FROM bookings b LEFT JOIN idempotency_keys k ON k.booking_id = b.id
			WHERE b.event_id = :eventId
			GROUP BY b.id""";

	@RepeatedTest(10)
	@DisplayName("Payment attempts per booking come back in booking order (query without ORDER BY)")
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
