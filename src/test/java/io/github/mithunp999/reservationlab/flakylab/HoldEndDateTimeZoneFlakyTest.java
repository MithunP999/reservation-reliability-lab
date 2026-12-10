package io.github.mithunp999.reservationlab.flakylab;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.qameta.allure.Feature;

/**
 * Case 4, time zone. Deliberately flaky: lab only. The app's clock is UTC, but {@code LocalDate.now()} uses the JVM's
 * default zone, so the two dates differ for part of every day (and whenever the hold crosses midnight UTC). Reproduce
 * with {@code -DargLine=-Duser.timezone=Pacific/Kiritimati} (fails when UTC is 10:00 or later) or
 * {@code Etc/GMT+12} (fails before 12:00 UTC). Fixed version: {@link HoldEndDateTimeZoneFixedTest}.
 */
@Tag("flaky-lab")
@Feature("Flaky-test lab")
@DisplayName("Flaky lab: time zone")
class HoldEndDateTimeZoneFlakyTest extends UncontrolledApiTestSupport {

	@Test
	@DisplayName("The hold ends today (LocalDate.now() in the JVM's default zone vs the app's UTC clock)")
	void holdEndsToday() {
		String id = createHeld();

		Instant holdExpiresAt = Instant.parse(given().get("/bookings/{id}", id).then().statusCode(200).extract()
				.path("holdExpiresAt"));

		assertThat(LocalDate.ofInstant(holdExpiresAt, ZoneOffset.UTC)).isEqualTo(LocalDate.now());
	}
}
