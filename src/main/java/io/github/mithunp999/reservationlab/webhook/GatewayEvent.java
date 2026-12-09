package io.github.mithunp999.reservationlab.webhook;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A payment result the gateway posts to us; {@code reference} is the booking id, and {@code paymentId} is the merchant
 * reference we sent with the charge.
 */
public record GatewayEvent(@NotBlank String eventId, @NotNull UUID reference, @NotNull UUID paymentId,
		@NotBlank String gatewayRef, @NotNull Status status) {

	public enum Status {
		SUCCEEDED, FAILED
	}
}
