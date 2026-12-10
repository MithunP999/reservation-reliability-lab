package io.github.mithunp999.reservationlab.payment;

import java.net.URI;
import java.time.Clock;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;

import io.github.mithunp999.reservationlab.booking.Booking;
import io.github.mithunp999.reservationlab.booking.BookingNotFoundException;
import io.github.mithunp999.reservationlab.booking.BookingRepository;
import io.github.mithunp999.reservationlab.booking.BookingService;
import io.github.mithunp999.reservationlab.booking.BookingStatus;
import io.github.mithunp999.reservationlab.booking.IllegalTransitionException;
import io.github.mithunp999.reservationlab.common.ApiProblemException;
import io.github.mithunp999.reservationlab.common.Problems;
import io.github.mithunp999.reservationlab.gateway.ChargeRequest;
import io.github.mithunp999.reservationlab.gateway.ChargeResult;
import io.github.mithunp999.reservationlab.gateway.PaymentGateway;
import io.github.mithunp999.reservationlab.payment.IdempotencyStore.Claim;
import io.github.mithunp999.reservationlab.payment.IdempotencyStore.Entry;
import io.github.mithunp999.reservationlab.payment.IdempotencyStore.Fingerprint;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PaymentService {

	private final BookingService bookings;
	private final BookingRepository repository;
	private final PaymentGateway gateway;
	private final IdempotencyStore store;
	private final Clock clock;
	private final JsonMapper mapper;

	public PaymentService(BookingService bookings, BookingRepository repository, PaymentGateway gateway,
			IdempotencyStore store, Clock clock, JsonMapper mapper) {
		this.bookings = bookings;
		this.repository = repository;
		this.gateway = gateway;
		this.store = store;
		this.clock = clock;
		this.mapper = mapper;
	}

	public PaymentOutcome pay(UUID bookingId, String key, PaymentRequest request) {
		Claim claim = store.claim(key, new Fingerprint(bookingId, request.amountMinor(), request.currency()),
				UUID.randomUUID());
		Entry owned = claim.entry();
		switch (claim.decision()) {
			case REPLAY -> {
				return new PaymentOutcome(owned.storedStatus(), owned.storedBody(), true);
			}
			case IN_PROGRESS -> throw new ApiProblemException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS",
					"A request with this Idempotency-Key is still in progress");
			case REUSED -> throw new ApiProblemException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED",
					"This Idempotency-Key was already used for a different request");
			case NEW -> {
				try {
					claimBooking(bookingId, owned.paymentId(), request);
				}
				catch (BookingNotFoundException e) {
					return complete(key, owned, problem(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", e, bookingId));
				}
				catch (IllegalTransitionException e) {
					return complete(key, owned, problem(HttpStatus.CONFLICT, "ILLEGAL_TRANSITION", e, bookingId));
				}
				catch (RuntimeException e) {
					store.abandon(key, owned);
					throw e;
				}
			}
			case RESUME -> {
				// This key took the booking to PAYMENT_PENDING in the failed attempt, but a gateway callback may have
				// settled it since. Re-read before charging again.
				// Note: a callback that lands after this check is still safe: the gateway sees the same idempotency key
				// and deduplicates the charge.
				Booking current = bookings.get(bookingId); // lazy expiry: HELD past the hold reads EXPIRED
				// Another payment owning it means this one's charge failed and freed the booking first.
				boolean mine = owned.paymentId().equals(current.claimedBy());
				switch (current.status()) {
					case PAYMENT_PENDING -> {
						if (!mine) {
							return complete(key, owned, declined(bookingId));
						}
					}
					case CONFIRMED -> {
						if (!mine) {
							return complete(key, owned, declined(bookingId));
						}
						return complete(key, owned, HttpStatus.CREATED,
								new Payment(owned.paymentId(), bookingId, current.gatewayRef(),
									ChargeResult.Status.PENDING));
					}
					case HELD -> {
						return complete(key, owned, declined(bookingId));
					}
					default -> {
						return complete(key, owned, problem(HttpStatus.CONFLICT, "ILLEGAL_TRANSITION",
								new IllegalTransitionException(current.status(), BookingStatus.PAYMENT_PENDING),
								bookingId));
					}
				}
			}
		}
		return charge(bookingId, key, request, owned);
	}

	/** Claim before charging: only the caller that wins HELD -> PAYMENT_PENDING may call the gateway. */
	private void claimBooking(UUID bookingId, UUID paymentId, PaymentRequest request) {
		Booking current = bookings.get(bookingId);
		Booking pending = current.startPayment(clock).withCharge(paymentId, request.amountMinor(), request.currency());
		if (!repository.replace(current, pending)) {
			throw new IllegalTransitionException(bookings.get(bookingId).status(), BookingStatus.PAYMENT_PENDING);
		}
	}

	private PaymentOutcome charge(UUID bookingId, String key, PaymentRequest request, Entry owned) {
		ChargeResult result;
		try {
			// The client's key goes to the gateway, so a retry of this key is deduplicated there too.
			result = gateway.charge(
					new ChargeRequest(bookingId, request.amountMinor(), request.currency(), key, owned.paymentId()));
		}
		catch (RuntimeException e) {
			// Outcome unknown: the booking stays PAYMENT_PENDING and only this key may retry.
			store.retryable(key, owned);
			throw new ApiProblemException(HttpStatus.SERVICE_UNAVAILABLE, "GATEWAY_UNAVAILABLE",
					"Payment gateway unavailable; retry with the same Idempotency-Key");
		}

		if (result.status() == ChargeResult.Status.DECLINED) {
			// Release the booking before storing the 402, so a client that has seen 402 can pay again with a new key.
			updateIfPending(bookingId, owned.paymentId(), Booking::paymentFailed);
			return complete(key, owned, declined(bookingId));
		}
		updateIfPending(bookingId, owned.paymentId(), pending -> pending.withGatewayRef(result.gatewayRef()));
		return complete(key, owned, HttpStatus.CREATED,
				new Payment(owned.paymentId(), bookingId, result.gatewayRef(), result.status()));
	}

	/**
	 * A gateway callback can settle the booking before the charge response is handled, and another payment may have
	 * claimed it since. Either way the stored state stands: the status check skips a settled booking, and the SQL owner
	 * guard in replaceIfClaimedBy changes 0 rows for a booking this payment no longer owns.
	 */
	private void updateIfPending(UUID bookingId, UUID paymentId, UnaryOperator<Booking> change) {
		Booking current = bookings.get(bookingId);
		if (current.status() == BookingStatus.PAYMENT_PENDING) {
			repository.replaceIfClaimedBy(paymentId, change.apply(current));
		}
	}

	private PaymentOutcome complete(String key, Entry owned, ProblemDetail problem) {
		return complete(key, owned, HttpStatus.valueOf(problem.getStatus()), problem);
	}

	private PaymentOutcome complete(String key, Entry owned, HttpStatus status, Object body) {
		// Serialized once: the first response and every replay send this exact string.
		String json = mapper.writeValueAsString(body);
		store.complete(key, owned, status, json);
		return new PaymentOutcome(status, json, false);
	}

	private static ProblemDetail declined(UUID bookingId) {
		return withInstance(Problems.of(HttpStatus.PAYMENT_REQUIRED, "PAYMENT_DECLINED",
				"Payment declined for booking " + bookingId), bookingId);
	}

	private static ProblemDetail problem(HttpStatus status, String code, RuntimeException e, UUID bookingId) {
		return withInstance(Problems.of(status, code, e.getMessage()), bookingId);
	}

	/** Spring fills in {@code instance} only for a ProblemDetail it serializes itself; this one is stored as JSON. */
	private static ProblemDetail withInstance(ProblemDetail problem, UUID bookingId) {
		problem.setInstance(URI.create("/bookings/" + bookingId + "/payments"));
		return problem;
	}
}
