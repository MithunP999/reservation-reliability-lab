package io.github.mithunp999.reservationlab.flakylab;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Tag;
import org.springframework.test.context.TestPropertySource;

import io.qameta.allure.Feature;

/**
 * Case 1, timing. Deliberately flaky: lab only. The HELD check races the wall clock: the request round trip plus how
 * late {@code Thread.sleep} wakes up (JIT warm-up, GC, a busy CI runner) can carry it past the end of the hold. Fixed
 * version: {@link HoldExpiryTimingFixedTest}.
 */
@Tag("flaky-lab")
@Feature("Flaky-test lab")
@DisplayName("Flaky lab: timing")
@TestPropertySource(properties = "booking.hold-duration=300ms")
class HoldExpiryTimingFlakyTest extends UncontrolledApiTestSupport {

	@RepeatedTest(10)
	@DisplayName("HELD just before the hold ends, EXPIRED just after (system clock and sleeps)")
	void holdExpiresAfterHoldDuration() throws InterruptedException {
		String id = createHeld();

		Thread.sleep(280); // "just before" the 300ms hold ends
		assertStatus(id, "HELD");

		Thread.sleep(100);
		assertStatus(id, "EXPIRED");
	}
}
