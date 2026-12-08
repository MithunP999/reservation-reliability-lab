package io.github.mithunp999.reservationlab.payment;

import java.util.UUID;

import io.github.mithunp999.reservationlab.gateway.ChargeResult;

/**
 * Returned to the client, and stored as JSON under its Idempotency-Key.
 *
 * @param gatewayRef null when a gateway callback settled the charge before a retry of this key
 */
public record Payment(UUID paymentId, UUID bookingId, String gatewayRef, ChargeResult.Status status) {
}
