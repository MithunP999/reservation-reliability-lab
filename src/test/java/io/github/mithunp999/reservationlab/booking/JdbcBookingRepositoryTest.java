package io.github.mithunp999.reservationlab.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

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
	void replaceIfClaimedByChangesNothingForAnotherPayment() {
		var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
		Booking held = repository.save(Booking.hold("evt-1", 2, "a@example.test", clock, Duration.ofMinutes(10)));
		UUID owner = UUID.randomUUID();
		Booking pending = held.startPayment(clock).withCharge(owner, 150000L, "INR");
		assertThat(repository.replace(held, pending)).isTrue();

		assertThat(repository.replaceIfClaimedBy(UUID.randomUUID(), pending.paymentFailed())).isFalse();
		assertThat(repository.findById(held.id())).contains(pending);

		assertThat(repository.replaceIfClaimedBy(owner, pending.paymentFailed())).isTrue();
		assertThat(repository.findById(held.id())).contains(pending.paymentFailed());
	}

	@Test
	void replaceRefusesAClaimedBooking() {
		var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
		Booking held = repository.save(Booking.hold("evt-1", 2, "a@example.test", clock, Duration.ofMinutes(10)));
		Booking pending = held.startPayment(clock).withCharge(UUID.randomUUID(), 150000L, "INR");
		assertThat(repository.replace(held, pending)).isTrue();

		assertThatThrownBy(() -> repository.replace(pending, pending.paymentFailed()))
				.isInstanceOf(IllegalStateException.class);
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
