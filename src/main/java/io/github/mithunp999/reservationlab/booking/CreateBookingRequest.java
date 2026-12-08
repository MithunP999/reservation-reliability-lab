package io.github.mithunp999.reservationlab.booking;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CreateBookingRequest(
		// Postgres text cannot hold a NUL character.
		@NotBlank @Pattern(regexp = "[^\\x00]*", message = "must not contain NUL characters") String eventId,
		@NotNull @Min(1) @Max(6) Integer seats,
		@NotBlank @Email String customerEmail) {
}
