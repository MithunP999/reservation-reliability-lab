package io.github.mithunp999.reservationlab.webhook;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Note: event ids are never cleaned up, the same ceiling as IdempotencyStore. */
@Component
public class ProcessedEvents {

	private final JdbcClient jdbc;

	public ProcessedEvents(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Of any number of concurrent deliveries of an event, exactly one gets {@code true}. Inside a transaction, a
	 * racing claim waits for it to end: it loses after a commit and takes the event after a rollback.
	 */
	public boolean claim(String eventId) {
		return jdbc.sql("INSERT INTO processed_events (event_id) VALUES (:eventId) ON CONFLICT (event_id) DO NOTHING")
				.param("eventId", eventId)
				.update() == 1;
	}
}
