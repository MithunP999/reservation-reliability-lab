package io.github.mithunp999.reservationlab.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import io.github.mithunp999.reservationlab.support.MutableClock;
import io.github.mithunp999.reservationlab.support.PostgresTestSupport;

@SpringBootTest
class JdbcBookingRepositoryTest extends PostgresTestSupport {

	@Autowired
	BookingRepository repository;

	@Test
	void replaceOnlySucceedsWhenExpectedIsStillStored() {
		var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
		Booking held = repository.save(Booking.hold("evt-1", 2, "a@example.test", clock, Duration.ofMinutes(10)));
		Booking pending = held.startPayment(clock);

		assertThat(repository.replace(held, pending)).isTrue();
		// A second writer that still holds the old HELD value loses.
		assertThat(repository.replace(held, held.cancel(clock))).isFalse();
		assertThat(repository.findById(held.id())).contains(pending);
	}

	@Test
	void timesReadBackExactlyAsReturnedOnCreate() {
		// Postgres keeps microseconds; a system clock can be finer than that.
		var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00.123456789Z"));
		Booking held = repository.save(Booking.hold("evt-1", 2, "a@example.test", clock, Duration.ofMinutes(10)));

		assertThat(repository.findById(held.id())).contains(held);
	}
}
