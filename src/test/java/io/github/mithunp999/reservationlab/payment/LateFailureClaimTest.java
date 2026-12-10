package io.github.mithunp999.reservationlab.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.mithunp999.reservationlab.booking.Booking;
import io.github.mithunp999.reservationlab.booking.BookingStatus;
import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import io.restassured.response.Response;

/**
 * Key A's charge is slow. While the gateway holds A's answer, A's FAILED callback frees the booking and key B claims it
 * and charges. Everything that arrives for A after that must leave B's claim alone. Deterministic: the steps run inside
 * A's charge, on its request thread, before the gateway answers A.
 */
@Feature("Claim ownership")
@DisplayName("A late failure never frees another payment's claim")
class LateFailureClaimTest extends ApiTestBase {

	private static final String A_BODY = """
			{"amountMinor": 150000, "currency": "INR"}""";
	private static final String B_BODY = """
			{"amountMinor": 99000, "currency": "USD"}""";

	@Test
	@Story("Late failure")
	@DisplayName("A's late 402 and a second FAILED for A leave B's claim alone: "
			+ "C gets 409, 2 charges, at most 1 success")
	void lateFailureDoesNotFreeAnotherPaymentsClaim() {
		String id = createHeld();
		AtomicReference<Response> b = new AtomicReference<>();
		gateway.duringCharge(once(() -> {
			signedCallback(event("evt-1", id, lastPaymentId(), "FAILED")).then().statusCode(200)
					.body("result", equalTo("APPLIED"));
			b.set(pay(id, B_BODY, "key-b"));
			gateway.declineCharges(); // A's slow answer is a decline
		}));

		Response a = pay(id, A_BODY, "key-a");
		String paymentA = gateway.calls().getFirst().paymentId().toString();
		signedCallback(event("evt-2", id, paymentA, "FAILED")).then().statusCode(200)
				.body("result", equalTo("IGNORED"));

		a.then().statusCode(402);
		b.get().then().statusCode(201);
		Booking booking = storedBooking(id);
		assertThat(booking.status()).isEqualTo(BookingStatus.PAYMENT_PENDING);
		assertThat(booking.claimedBy()).hasToString(b.get().path("paymentId"));

		Response c = pay(id, A_BODY, "key-c");

		c.then().statusCode(409).body("code", equalTo("ILLEGAL_TRANSITION"));
		assertThat(gateway.calls()).hasSize(2);
		assertThat(List.of(a, b.get(), c)).filteredOn(r -> r.statusCode() == 201).hasSizeLessThanOrEqualTo(1);
	}

	@Test
	@Story("Stale write")
	@DisplayName("A's late charge answer doesn't overwrite B's amount, currency or gatewayRef")
	void lateChargeAnswerDoesNotOverwriteAnotherPaymentsCharge() {
		String id = createHeld();
		AtomicReference<Response> b = new AtomicReference<>();
		gateway.duringCharge(once(() -> {
			signedCallback(event("evt-1", id, lastPaymentId(), "FAILED")).then().statusCode(200)
					.body("result", equalTo("APPLIED"));
			b.set(pay(id, B_BODY, "key-b"));
		}));

		pay(id, A_BODY, "key-a").then().statusCode(201).body("gatewayRef", equalTo("fake-ref-1"));

		b.get().then().statusCode(201).body("gatewayRef", equalTo("fake-ref-2"));
		Booking booking = storedBooking(id);
		assertThat(booking.status()).isEqualTo(BookingStatus.PAYMENT_PENDING);
		assertThat(booking.amountMinor()).isEqualTo(99000L);
		assertThat(booking.currency()).isEqualTo("USD");
		assertThat(booking.gatewayRef()).isEqualTo("fake-ref-2");
		assertThat(booking.claimedBy()).isEqualTo(UUID.fromString(b.get().path("paymentId")));
	}

	/** Only the first charge (A's) runs the steps; B's charge, nested inside it, must not run them again. */
	private static Runnable once(Runnable steps) {
		AtomicBoolean ran = new AtomicBoolean();
		return () -> {
			if (ran.compareAndSet(false, true)) {
				steps.run();
			}
		};
	}
}
