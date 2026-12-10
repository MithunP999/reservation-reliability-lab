package io.github.mithunp999.reservationlab.flakylab;

import static io.restassured.RestAssured.given;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.Instant;


import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;

/** Case 4, time zone, fixed: one clock (the app's, injected) and one zone (UTC), whatever the JVM's zone is. */
@Feature("Flaky-test lab")
@DisplayName("Flaky lab, fixed: time zone")
class HoldEndDateTimeZoneFixedTest extends ApiTestBase {

	@Test
	@DisplayName("The hold's end date comes from the app clock in UTC, whatever the JVM's zone")
	void holdEndDateComesFromTheAppClock() {
		// 23:55 UTC: the 10-minute hold ends after midnight UTC, the case the flaky version gets wrong.
		clock.reset(Instant.parse("2026-01-01T23:55:00Z"));
		String id = createHeld();

		Instant holdExpiresAt = Instant.parse(given().get("/bookings/{id}", id).then().statusCode(200).extract()
				.path("holdExpiresAt"));

		LocalDate expected = LocalDate.ofInstant(clock.instant().plus(Duration.ofMinutes(10)), ZoneOffset.UTC);
		
		assertThat(LocalDate.ofInstant(holdExpiresAt, ZoneOffset.UTC)).isEqualTo(expected);
		assertThat(expected).isEqualTo(LocalDate.of(2026, 1, 2));
	}
}
