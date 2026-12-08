package io.github.mithunp999.reservationlab.booking;

import java.util.Optional;
import java.util.UUID;

public interface BookingRepository {

	Booking save(Booking booking);

	Optional<Booking> findById(UUID id);

	/**
	 * Atomic compare-and-set on the status: stores {@code updated} only if the stored status is still
	 * {@code expected.status()}.
	 */
	boolean replace(Booking expected, Booking updated);
}
