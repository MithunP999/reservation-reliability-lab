package io.github.mithunp999.reservationlab.booking;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcBookingRepository implements BookingRepository {

	private final JdbcClient jdbc;

	public JdbcBookingRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Booking save(Booking booking) {
		jdbc.sql("""
				INSERT INTO bookings (id, event_id, seats, customer_email, status, created_at, held_until,
					amount_minor, currency, gateway_ref)
				VALUES (:id, :eventId, :seats, :customerEmail, :status, :createdAt, :heldUntil,
					:amountMinor, :currency, :gatewayRef)""")
				.param("id", booking.id())
				.param("eventId", booking.eventId())
				.param("seats", booking.seats())
				.param("customerEmail", booking.customerEmail())
				.param("status", booking.status().name())
				.param("createdAt", utc(booking.createdAt()))
				.param("heldUntil", utc(booking.holdExpiresAt()))
				.param("amountMinor", booking.amountMinor())
				.param("currency", booking.currency())
				.param("gatewayRef", booking.gatewayRef())
				.update();
		return booking;
	}

	@Override
	public Optional<Booking> findById(UUID id) {
		return jdbc.sql("SELECT * FROM bookings WHERE id = :id").param("id", id)
				.query(JdbcBookingRepository::toBooking).optional();
	}

	/** The WHERE clause is the guard: of any number of concurrent moves out of a status, one changes the row. */
	@Override
	public boolean replace(Booking expected, Booking updated) {
		return jdbc.sql("""
				UPDATE bookings
				SET status = :status, amount_minor = :amountMinor, currency = :currency, gateway_ref = :gatewayRef
				WHERE id = :id AND status = :expectedStatus""")
				.param("status", updated.status().name())
				.param("amountMinor", updated.amountMinor())
				.param("currency", updated.currency())
				.param("gatewayRef", updated.gatewayRef())
				.param("id", expected.id())
				.param("expectedStatus", expected.status().name())
				.update() == 1;
	}

	private static Booking toBooking(ResultSet rs, int rowNum) throws SQLException {
		return new Booking(rs.getObject("id", UUID.class), rs.getString("event_id"), rs.getInt("seats"),
				rs.getString("customer_email"), BookingStatus.valueOf(rs.getString("status")),
				instant(rs, "created_at"), instant(rs, "held_until"), rs.getObject("amount_minor", Long.class),
				rs.getString("currency"), rs.getString("gateway_ref"));
	}

	/** The Postgres driver maps timestamptz to OffsetDateTime. */
	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, OffsetDateTime.class).toInstant();
	}
}
