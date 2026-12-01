package io.github.mithunp999.reservationlab.webhook;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** A payment result the gateway posts to us; {@code reference} is the booking id. */
public record GatewayEvent(@NotBlank String eventId, @NotNull UUID reference, @NotBlank String gatewayRef,
		@NotNull Status status) {

	public enum Status {
		SUCCEEDED, FAILED
	}
}
