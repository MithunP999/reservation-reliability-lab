package io.github.mithunp999.reservationlab.booking;

import java.util.Optional;
import java.util.UUID;

public interface BookingRepository {

	Booking save(Booking booking);

	Optional<Booking> findById(UUID id);

	/**
	 * Atomic compare-and-set on the status: stores {@code updated} only if the stored status is still
	 * {@code expected.status()}. Not for a claimed booking: from PAYMENT_PENDING it throws IllegalStateException, so
	 * every write after a claim goes through {@link #replaceIfClaimedBy}.
	 */
	boolean replace(Booking expected, Booking updated);

	/** Stores {@code updated} only while the booking is PAYMENT_PENDING and claimed by {@code paymentId}. */
	boolean replaceIfClaimedBy(UUID paymentId, Booking updated);
}
