package io.github.mithunp999.reservationlab.payment;

import java.util.UUID;

import io.github.mithunp999.reservationlab.gateway.ChargeResult;

/**
 * Returned to the client, and stored as JSON under its Idempotency-Key.
 *
 * @param gatewayRef when a gateway callback settled the booking before a retry of this key, the reference stored on the
 *        booking
 */
public record Payment(UUID paymentId, UUID bookingId, String gatewayRef, ChargeResult.Status status) {
}
