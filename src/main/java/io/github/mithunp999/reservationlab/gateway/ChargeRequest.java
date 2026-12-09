package io.github.mithunp999.reservationlab.gateway;

import java.util.UUID;

/**
 * {@code amountMinor} is in minor units (paise, cents). {@code paymentId} is our merchant reference: the gateway echoes
 * it in its callback, so the callback can be tied to the payment that owns the booking.
 */
public record ChargeRequest(UUID bookingId, long amountMinor, String currency, String idempotencyKey,
		UUID paymentId) {
}
