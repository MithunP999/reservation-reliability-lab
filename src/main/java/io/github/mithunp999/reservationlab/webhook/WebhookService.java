package io.github.mithunp999.reservationlab.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

	/**
	 * One transaction for the event claim and the booking change. If anything fails in between, even a crash, both roll
	 * back and the gateway's redelivery tries again.
	 */
	@Transactional
	public Outcome handle(GatewayEvent event) {
		find(event); // 404 before the claim, so an unknown reference never uses up the event id
		if (!processed.claim(event.eventId())) {
			return Outcome.DUPLICATE;
		}
		return apply(event);
	}

	/**
	 * Compare-and-set with retry, like BookingService.update. The read decides IGNORED; the owner guard in
	 * replaceIfClaimedBy keeps the write safe if the claim changes after it, and the retry then lands on IGNORED.
	 */
	private Outcome apply(GatewayEvent event) {
		while (true) {
			Booking stored = find(event);
			boolean owner = event.paymentId().equals(stored.claimedBy());
			if (!owner && event.status() == GatewayEvent.Status.SUCCEEDED) {
				log.warn("Gateway event {}: SUCCEEDED for payment {}, which does not own booking {} (status {}). "
						+ "Money was taken for a stale payment; it needs a refund", event.eventId(), event.paymentId(),
						stored.id(), stored.status());
				return Outcome.IGNORED;
			}
			if (!owner || stored.status() != BookingStatus.PAYMENT_PENDING) {
				// Never revive EXPIRED/CANCELLED, flip CONFIRMED, or touch another payment's claim.
				log.info("Ignoring gateway event {} ({}) for payment {} on booking {} in status {}", event.eventId(),
						event.status(), event.paymentId(), stored.id(), stored.status());
				return Outcome.IGNORED;
			}
			// SUCCEEDED confirms even past holdExpiresAt (the money moved). FAILED goes back to HELD, and lazy expiry
			// shows EXPIRED on the next read if the hold has passed.
			Booking next = event.status() == GatewayEvent.Status.SUCCEEDED
					? stored.paymentSucceeded().withGatewayRef(event.gatewayRef())
					: stored.paymentFailed();
			if (repository.replaceIfClaimedBy(event.paymentId(), next)) {
				return Outcome.APPLIED;
			}
		}
	}

	private Booking find(GatewayEvent event) {
		return repository.findById(event.reference())
				.orElseThrow(() -> new BookingNotFoundException(event.reference()));
	}
}
