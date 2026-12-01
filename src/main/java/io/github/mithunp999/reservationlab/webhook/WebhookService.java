package io.github.mithunp999.reservationlab.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import io.github.mithunp999.reservationlab.booking.Booking;
import io.github.mithunp999.reservationlab.booking.BookingNotFoundException;
import io.github.mithunp999.reservationlab.booking.BookingRepository;
import io.github.mithunp999.reservationlab.booking.BookingStatus;

@Service
public class WebhookService {

	private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

	public enum Outcome {
		APPLIED, DUPLICATE, IGNORED
	}

	private final BookingRepository repository;
	private final ProcessedEvents processed;

	public WebhookService(BookingRepository repository, ProcessedEvents processed) {
		this.repository = repository;
		this.processed = processed;
	}

	public Outcome handle(GatewayEvent event) {
		find(event); // 404 before the claim, so an unknown reference never uses up the event id
		if (!processed.claim(event.eventId())) {
			return Outcome.DUPLICATE;
		}
		try {
			return apply(event);
		}
		catch (RuntimeException e) {
			// Let the gateway's redelivery try again.
			processed.release(event.eventId());
			throw e;
		}
	}

	/** Compare-and-set with retry, like BookingService.update: a lost race re-reads and re-checks the status. */
	private Outcome apply(GatewayEvent event) {
		while (true) {
			Booking stored = find(event);
			if (stored.status() != BookingStatus.PAYMENT_PENDING) {
				// Never revive EXPIRED/CANCELLED or flip CONFIRMED.
				log.info("Ignoring gateway event {} ({}) for booking {} in status {}", event.eventId(),
						event.status(), stored.id(), stored.status());
				return Outcome.IGNORED;
			}
			// SUCCEEDED confirms even past holdExpiresAt (the money moved). FAILED goes back to HELD, and lazy expiry
			// shows EXPIRED on the next read if the hold has passed.
			Booking next = event.status() == GatewayEvent.Status.SUCCEEDED ? stored.paymentSucceeded()
					: stored.paymentFailed();
			if (repository.replace(stored, next)) {
				return Outcome.APPLIED;
			}
		}
	}

	private Booking find(GatewayEvent event) {
		return repository.findById(event.reference())
				.orElseThrow(() -> new BookingNotFoundException(event.reference()));
	}
}
