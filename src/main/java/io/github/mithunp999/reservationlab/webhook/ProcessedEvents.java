package io.github.mithunp999.reservationlab.webhook;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/** Note: in memory, unbounded and lost on restart, the same ceiling as IdempotencyStore. */
@Component
public class ProcessedEvents {

	private final Set<String> ids = ConcurrentHashMap.newKeySet();

	/** One atomic call: of any number of concurrent deliveries of an event, exactly one gets {@code true}. */
	public boolean claim(String eventId) {
		return ids.add(eventId);
	}

	public void release(String eventId) {
		ids.remove(eventId);
	}

	public void clear() {
		ids.clear();
	}
}
