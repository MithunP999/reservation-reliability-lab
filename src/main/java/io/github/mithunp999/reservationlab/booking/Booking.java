package io.github.mithunp999.reservationlab.booking;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * {@code amountMinor}, {@code currency} and {@code gatewayRef} describe the charge that is pending or confirmed, and
 * {@code claimedBy} is the payment that owns it (on CONFIRMED: the payment that paid). They are null until a payment
 * claims the booking, and again once it goes back to HELD.
 */
public record Booking(UUID id, String eventId, int seats, String customerEmail, BookingStatus status,
		Instant createdAt, Instant holdExpiresAt, Long amountMinor, String currency, String gatewayRef,
		UUID claimedBy) {

	public Booking {
		Objects.requireNonNull(id);
		Objects.requireNonNull(eventId);
		Objects.requireNonNull(customerEmail);
		Objects.requireNonNull(status);
		Objects.requireNonNull(createdAt);
		Objects.requireNonNull(holdExpiresAt);
		if (seats <= 0) {
			throw new IllegalArgumentException("seats must be positive");
		}
	}

	public static Booking hold(String eventId, int seats, String customerEmail, Clock clock, Duration holdDuration) {
		// Postgres keeps microseconds: cut here, so a created booking equals the one read back.
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		return new Booking(UUID.randomUUID(), eventId, seats, customerEmail, BookingStatus.HELD, now,
				now.plus(holdDuration), null, null, null, null);
	}

	/** Lazy expiry: only HELD expires. PAYMENT_PENDING is left alone because the money may still arrive. */
	public Booking refreshExpiry(Clock clock) {
		if (status == BookingStatus.HELD && clock.instant().isAfter(holdExpiresAt)) {
			return moveTo(BookingStatus.EXPIRED);
		}
		return this;
	}

	public Booking startPayment(Clock clock) {
		return refreshExpiry(clock).moveTo(BookingStatus.PAYMENT_PENDING);
	}

	public Booking cancel(Clock clock) {
		return refreshExpiry(clock).moveTo(BookingStatus.CANCELLED);
	}

	public Booking paymentSucceeded() {
		return moveTo(BookingStatus.CONFIRMED);
	}

	public Booking paymentFailed() {
		return moveTo(BookingStatus.HELD);
	}

	public Booking withCharge(UUID paymentId, long amountMinor, String currency) {
		return new Booking(id, eventId, seats, customerEmail, status, createdAt, holdExpiresAt, amountMinor, currency,
				gatewayRef, paymentId);
	}

	public Booking withGatewayRef(String gatewayRef) {
		return new Booking(id, eventId, seats, customerEmail, status, createdAt, holdExpiresAt, amountMinor, currency,
				gatewayRef, claimedBy);
	}

	private Booking moveTo(BookingStatus next) {
		if (!status.canMoveTo(next)) {
			throw new IllegalTransitionException(status, next);
		}
		boolean released = next == BookingStatus.HELD;
		return new Booking(id, eventId, seats, customerEmail, next, createdAt, holdExpiresAt,
				released ? null : amountMinor, released ? null : currency, released ? null : gatewayRef,
				released ? null : claimedBy);
	}
}
