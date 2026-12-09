package io.github.mithunp999.reservationlab.support;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import io.github.mithunp999.reservationlab.booking.Booking;
import io.github.mithunp999.reservationlab.booking.BookingRepository;

/** API tests against the @Primary {@link FakePaymentGateway}. */
@Import({ TestClockConfig.class, TestGatewayConfig.class })
public abstract class ApiTestBase extends ApiTestSupport {

	@Autowired
	protected FakePaymentGateway gateway;

	@Autowired
	private BookingRepository bookingRepository;

	@BeforeEach
	void resetGateway() {
		gateway.reset();
	}

	/** The payment id sent with the latest charge, as the gateway would echo it in a callback. */
	protected String lastPaymentId() {
		return gateway.calls().getLast().paymentId().toString();
	}

	/** The row as stored, including what the API doesn't show (amount, gatewayRef, claimedBy). */
	protected Booking storedBooking(String id) {
		return bookingRepository.findById(UUID.fromString(id)).orElseThrow();
	}
}
