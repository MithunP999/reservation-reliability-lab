package io.github.mithunp999.reservationlab.payment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Idempotency-Key results in Postgres. Every state change is one atomic statement whose row count decides who won: the
 * primary key lets one request insert a key, and {@code WHERE state = ...} lets one request move it on. Only the
 * request that moved a key to IN_PROGRESS changes it afterwards.
 * <p>
 * Note: keys are never cleaned up, and a crash during a charge leaves its key IN_PROGRESS.
 */
@Component
public class IdempotencyStore {

	private static final int MAX_CLAIM_ATTEMPTS = 5;

	public enum State {
		IN_PROGRESS, RETRYABLE, COMPLETED
	}

	public enum Decision {
		/** New key: the caller owns it and must claim the booking. */
		NEW,
		/** A previous attempt failed at the gateway: the caller owns it again and already holds the booking. */
		RESUME,
		/** A result is stored: return it. */
		REPLAY,
		/** Another request with this key is running. */
		IN_PROGRESS,
		/** The key was used for a different request. */
		REUSED
	}

	/** What the key was first used for. Stored as plain columns, so a mismatch is exact and readable. */
	public record Fingerprint(UUID bookingId, long amountMinor, String currency) {
	}

	/** {@code storedBody} is the response JSON exactly as it was first sent. */
	public record Entry(Fingerprint fingerprint, State state, UUID paymentId, HttpStatus storedStatus,
			String storedBody) {

		Entry withState(State next) {
			return new Entry(fingerprint, next, paymentId, storedStatus, storedBody);
		}
	}

	public record Claim(Decision decision, Entry entry) {
	}

	private final JdbcClient jdbc;

	public IdempotencyStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Claim claim(String key, Fingerprint fingerprint, UUID newPaymentId) {
		// Goes round again only when another request changed the key between two statements.
		for (int attempt = 0; attempt < MAX_CLAIM_ATTEMPTS; attempt++) {
			if (insert(key, fingerprint, newPaymentId)) {
				return new Claim(Decision.NEW, new Entry(fingerprint, State.IN_PROGRESS, newPaymentId, null, null));
			}
			Optional<Entry> found = find(key);
			if (found.isEmpty()) {
				continue; // abandoned since the insert: try to take it
			}
			Entry existing = found.get();
			if (!existing.fingerprint().equals(fingerprint)) {
				return new Claim(Decision.REUSED, existing);
			}
			switch (existing.state()) {
				case IN_PROGRESS -> {
					return new Claim(Decision.IN_PROGRESS, existing);
				}
				case COMPLETED -> {
					return new Claim(Decision.REPLAY, existing);
				}
				case RETRYABLE -> {
					if (resume(key)) {
						return new Claim(Decision.RESUME, existing.withState(State.IN_PROGRESS));
					}
				}
			}
		}
		throw new IllegalStateException(
				"Idempotency key " + key + " still changing after " + MAX_CLAIM_ATTEMPTS + " claim attempts");
	}

	/** Stores the final result. Throws if the caller no longer owns the key. */
	public void complete(String key, Entry owned, HttpStatus status, String body) {
		requireOwned(key, jdbc.sql("""
				UPDATE idempotency_keys
				SET state = 'COMPLETED', response_status = :status, response_body = :body
				WHERE idempotency_key = :key AND payment_id = :paymentId AND state = 'IN_PROGRESS'""")
				.param("status", status.value())
				.param("body", body)
				.param("key", key)
				.param("paymentId", owned.paymentId())
				.update());
	}

	public void retryable(String key, Entry owned) {
		requireOwned(key, jdbc.sql("""
				UPDATE idempotency_keys SET state = 'RETRYABLE'
				WHERE idempotency_key = :key AND payment_id = :paymentId AND state = 'IN_PROGRESS'""")
				.param("key", key)
				.param("paymentId", owned.paymentId())
				.update());
	}

	/** Frees a key after an unexpected error before the booking was claimed, so a bug cannot lock it forever. */
	public void abandon(String key, Entry owned) {
		jdbc.sql("""
				DELETE FROM idempotency_keys
				WHERE idempotency_key = :key AND payment_id = :paymentId AND state = 'IN_PROGRESS'""")
				.param("key", key)
				.param("paymentId", owned.paymentId())
				.update();
	}

	private boolean insert(String key, Fingerprint fingerprint, UUID paymentId) {
		return jdbc.sql("""
				INSERT INTO idempotency_keys (idempotency_key, booking_id, amount_minor, currency, payment_id, state)
				VALUES (:key, :bookingId, :amountMinor, :currency, :paymentId, 'IN_PROGRESS')
				ON CONFLICT (idempotency_key) DO NOTHING""")
				.param("key", key)
				.param("bookingId", fingerprint.bookingId())
				.param("amountMinor", fingerprint.amountMinor())
				.param("currency", fingerprint.currency())
				.param("paymentId", paymentId)
				.update() == 1;
	}

	private boolean resume(String key) {
		return jdbc.sql("""
				UPDATE idempotency_keys SET state = 'IN_PROGRESS'
				WHERE idempotency_key = :key AND state = 'RETRYABLE'""")
				.param("key", key)
				.update() == 1;
	}

	private Optional<Entry> find(String key) {
		return jdbc.sql("SELECT * FROM idempotency_keys WHERE idempotency_key = :key").param("key", key)
				.query(IdempotencyStore::toEntry).optional();
	}

	private static Entry toEntry(ResultSet rs, int rowNum) throws SQLException {
		Integer status = rs.getObject("response_status", Integer.class);
		return new Entry(
				new Fingerprint(rs.getObject("booking_id", UUID.class), rs.getLong("amount_minor"),
						rs.getString("currency")),
				State.valueOf(rs.getString("state")), rs.getObject("payment_id", UUID.class),
				status == null ? null : HttpStatus.valueOf(status), rs.getString("response_body"));
	}

	private static void requireOwned(String key, int rowsChanged) {
		if (rowsChanged != 1) {
			throw new IllegalStateException("Idempotency entry " + key + " changed while owned");
		}
	}
}
