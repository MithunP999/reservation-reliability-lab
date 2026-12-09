package io.github.mithunp999.reservationlab.booking;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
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
					amount_minor, currency, gateway_ref, claimed_by)
				VALUES (:id, :eventId, :seats, :customerEmail, :status, :createdAt, :heldUntil,
					:amountMinor, :currency, :gatewayRef, :claimedBy)""")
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
				.param("claimedBy", booking.claimedBy())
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
		if (expected.status() == BookingStatus.PAYMENT_PENDING) {
			// A status-only guard can't tell one payment's claim from the next one's.
			throw new IllegalStateException("A claimed booking changes only through replaceIfClaimedBy");
		}
		return jdbc.sql("""
				UPDATE bookings
				SET status = :status, amount_minor = :amountMinor, currency = :currency, gateway_ref = :gatewayRef,
					claimed_by = :claimedBy
				WHERE id = :id AND status = :expectedStatus""")
				.params(columns(updated))
				.param("id", expected.id())
				.param("expectedStatus", expected.status().name())
				.update() == 1;
	}

	/** Every write after a claim: a payment that no longer owns the booking changes 0 rows. */
	@Override
	public boolean replaceIfClaimedBy(UUID paymentId, Booking updated) {
		return jdbc.sql("""
				UPDATE bookings
				SET status = :status, amount_minor = :amountMinor, currency = :currency, gateway_ref = :gatewayRef,
					claimed_by = :claimedBy
				WHERE id = :id AND status = 'PAYMENT_PENDING' AND claimed_by = :paymentId""")
				.params(columns(updated))
				.param("id", updated.id())
				.param("paymentId", paymentId)
				.update() == 1;
	}

	private static Map<String, Object> columns(Booking b) {
		// HashMap: Map.of rejects the null columns of a HELD booking.
		Map<String, Object> columns = new HashMap<>();
		columns.put("status", b.status().name());
		columns.put("amountMinor", b.amountMinor());
		columns.put("currency", b.currency());
		columns.put("gatewayRef", b.gatewayRef());
		columns.put("claimedBy", b.claimedBy());
		return columns;
	}

	private static Booking toBooking(ResultSet rs, int rowNum) throws SQLException {
		return new Booking(rs.getObject("id", UUID.class), rs.getString("event_id"), rs.getInt("seats"),
				rs.getString("customer_email"), BookingStatus.valueOf(rs.getString("status")),
				instant(rs, "created_at"), instant(rs, "held_until"), rs.getObject("amount_minor", Long.class),
				rs.getString("currency"), rs.getString("gateway_ref"), rs.getObject("claimed_by", UUID.class));
	}

	/** The Postgres driver maps timestamptz to OffsetDateTime. */
	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, OffsetDateTime.class).toInstant();
	}
}
