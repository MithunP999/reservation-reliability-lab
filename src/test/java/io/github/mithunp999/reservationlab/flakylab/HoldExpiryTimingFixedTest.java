package io.github.mithunp999.reservationlab.flakylab;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;

/** Case 1, timing, fixed: the app's clock is the test's MutableClock, so "just before" is exact and nothing waits. */
@Feature("Flaky-test lab")
@DisplayName("Flaky lab, fixed: timing")
class HoldExpiryTimingFixedTest extends ApiTestBase {

	@Test
	@DisplayName("HELD one second before the 10-minute hold ends, EXPIRED one second after (controllable clock)")
	void holdExpiresAfterHoldDuration() {
		String id = createHeld();

		clock.advance(Duration.ofMinutes(9).plusSeconds(59));
		assertStatus(id, "HELD");

		clock.advance(Duration.ofSeconds(2));
		assertStatus(id, "EXPIRED");
	}
}
