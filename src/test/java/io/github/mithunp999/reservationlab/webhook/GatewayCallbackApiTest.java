package io.github.mithunp999.reservationlab.webhook;

import static io.restassured.RestAssured.given;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import io.github.mithunp999.reservationlab.booking.Booking;
import io.github.mithunp999.reservationlab.booking.BookingStatus;
import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import io.restassured.response.Response;

@Feature("Gateway callbacks")
@DisplayName("Gateway callbacks")
class GatewayCallbackApiTest extends ApiTestBase {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";
	private static final String OTHER = """
			{"amountMinor": 99000, "currency": "USD"}""";
	private static final Duration PAST_HOLD = Duration.ofMinutes(11);
	private static final int THREADS = 10;

	@Test
	@Story("Apply once")
	@DisplayName("SUCCEEDED confirms the booking; the same event again is a 200 duplicate")
	void succeededConfirmsAndDuplicateIsIgnored() {
		String id = pending();
		byte[] body = event("evt-1", id, lastPaymentId(), "SUCCEEDED");

		signedCallback(body).then().statusCode(200).body("result", equalTo("APPLIED"));
		assertStatus(id, "CONFIRMED");

		signedCallback(body).then().statusCode(200).body("result", equalTo("DUPLICATE"));
		assertStatus(id, "CONFIRMED");
	}

	@Test
	@Story("Hold passed")
	@DisplayName("SUCCEEDED after the hold has passed still confirms: the money moved")
	void succeededAfterHoldPassedConfirms() {
		String id = pending();
		clock.advance(PAST_HOLD);

		signedCallback(event("evt-1", id, lastPaymentId(), "SUCCEEDED")).then().statusCode(200)
				.body("result", equalTo("APPLIED"));

		assertStatus(id, "CONFIRMED");
	}

	@Test
	@Story("Hold passed")
	@DisplayName("FAILED after the hold has passed: the next GET shows EXPIRED")
	void failedAfterHoldPassedExpires() {
		String id = pending();
		clock.advance(PAST_HOLD);

		signedCallback(event("evt-1", id, lastPaymentId(), "FAILED")).then().statusCode(200)
				.body("result", equalTo("APPLIED"));

		assertStatus(id, "EXPIRED");
	}

	@Test
	@Story("Signature")
	@DisplayName("Missing or wrong signature returns 401 and leaves the booking alone")
	void badSignatureReturns401() {
		String id = pending();
		byte[] succeeded = event("evt-1", id, lastPaymentId(), "SUCCEEDED");
		byte[] failed = event("evt-1", id, lastPaymentId(), "FAILED");
		String ts = now();

		callback(succeeded, ts, null).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));
		// Signed for one body, sent with another: a tampered status.
		callback(failed, ts, sign(ts, succeeded)).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));

		assertStatus(id, "PAYMENT_PENDING");
	}

	@Test
	@Story("Signature")
	@DisplayName("The signature is checked before the body: an unsigned malformed body returns 401")
	void unsignedMalformedBodyReturns401() {
		byte[] body = "not json".getBytes(StandardCharsets.UTF_8);

		callback(body, now(), null).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "not json", """
			{"eventId": "evt-1", "reference": "%s", "status": "SUCCEEDED"}""", """
			{"eventId": "evt-1", "reference": "%s", "gatewayRef": "gw-1", "status": "MAYBE"}""", """
			{"eventId": "evt-1", "reference": "%s", "gatewayRef": "gw-1", "status": "SUCCEEDED"}""" })
	@Story("Validation")
	@DisplayName("A signed but invalid body returns 400")
	void signedInvalidBodyReturns400(String template) {
		String id = pending();
		byte[] body = template.formatted(id).getBytes(StandardCharsets.UTF_8);

		signedCallback(body).then().statusCode(400).body("code", equalTo("VALIDATION_FAILED"));

		assertStatus(id, "PAYMENT_PENDING");
	}

	@Test
	@Story("Claim ownership")
	@DisplayName("SUCCEEDED for a payment that no longer owns the booking: IGNORED, recorded, booking unchanged, WARN")
	@ExtendWith(OutputCaptureExtension.class)
	void succeededForPaymentThatLostTheClaimIsIgnored(CapturedOutput output) {
		String id = pending();
		String paymentA = lastPaymentId();
		signedCallback(event("evt-1", id, paymentA, "FAILED")).then().statusCode(200)
				.body("result", equalTo("APPLIED"));
		String paymentB = pay(id, OTHER).then().statusCode(201).extract().path("paymentId");
		Booking before = storedBooking(id);
		byte[] stale = event("evt-2", id, paymentA, "SUCCEEDED");

		signedCallback(stale).then().statusCode(200).body("result", equalTo("IGNORED"));

		assertThat(storedBooking(id)).isEqualTo(before);
		assertThat(before.status()).isEqualTo(BookingStatus.PAYMENT_PENDING);
		assertThat(before.claimedBy()).hasToString(paymentB);
		signedCallback(stale).then().statusCode(200).body("result", equalTo("DUPLICATE"));
		assertThat(output).contains("WARN").contains("SUCCEEDED for payment " + paymentA
				+ ", which does not own booking " + id);
		signedCallback(event("evt-3", id, paymentB, "SUCCEEDED")).then().statusCode(200)
				.body("result", equalTo("APPLIED"));
		assertStatus(id, "CONFIRMED");
	}

	@Test
	@Story("Claim ownership")
	@DisplayName("FAILED from the payment that already confirmed the booking: IGNORED, the booking stays CONFIRMED")
	void failedAfterOwnerConfirmedIsIgnored() {
		String id = pending();
		String paymentId = lastPaymentId();
		signedCallback(event("evt-1", id, paymentId, "SUCCEEDED")).then().statusCode(200)
				.body("result", equalTo("APPLIED"));

		signedCallback(event("evt-2", id, paymentId, "FAILED")).then().statusCode(200)
				.body("result", equalTo("IGNORED"));

		assertStatus(id, "CONFIRMED");
		assertThat(storedBooking(id).claimedBy()).hasToString(paymentId);
	}

	@Test
	@Story("Unknown booking")
	@DisplayName("A signed event for an unknown booking returns 404")
	void unknownReferenceReturns404() {
		signedCallback(event("evt-1", UUID.randomUUID().toString(), UUID.randomUUID().toString(), "SUCCEEDED"))
				.then().statusCode(404)
				.body("code", equalTo("BOOKING_NOT_FOUND"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "CANCELLED", "EXPIRED" })
	@Story("Not pending")
	@DisplayName("An event for a booking that is no longer pending is ignored")
	void finishedBookingIsIgnored(String status) {
		String id = createHeld();
		if (status.equals("CANCELLED")) {
			given().post("/bookings/{id}/cancel", id).then().statusCode(200);
		}
		else {
			clock.advance(PAST_HOLD);
		}
		assertStatus(id, status);

		// Never charged, so no payment of ours owns it.
		signedCallback(event("evt-1", id, UUID.randomUUID().toString(), "SUCCEEDED")).then().statusCode(200)
				.body("result", equalTo("IGNORED"));

		assertStatus(id, status);
	}

	@Test
	@Story("Replay window")
	@DisplayName("A fresh timestamp is applied")
	void freshTimestampIsApplied() {
		String id = pending();

		signedCallback(event("evt-1", id, lastPaymentId(), "SUCCEEDED")).then().statusCode(200)
				.body("result", equalTo("APPLIED"));

		assertStatus(id, "CONFIRMED");
	}

	@ParameterizedTest
	@ValueSource(longs = { -301, 301 })
	@Story("Replay window")
	@DisplayName("A correctly signed timestamp more than 300s from now, past or future, returns 401 STALE_EVENT")
	void staleTimestampReturns401(long offsetSeconds) {
		String id = pending();
		byte[] body = event("evt-1", id, lastPaymentId(), "SUCCEEDED");
		String ts = offset(offsetSeconds);

		callback(body, ts, sign(ts, body)).then().statusCode(401).body("code", equalTo("STALE_EVENT"));

		assertStatus(id, "PAYMENT_PENDING");
	}

	@ParameterizedTest
	@ValueSource(longs = { -300, 300 })
	@Story("Replay window")
	@DisplayName("A timestamp exactly 300s from now is accepted")
	void timestampAtToleranceIsAccepted(long offsetSeconds) {
		String id = pending();
		byte[] body = event("evt-1", id, lastPaymentId(), "SUCCEEDED");
		String ts = offset(offsetSeconds);

		callback(body, ts, sign(ts, body)).then().statusCode(200).body("result", equalTo("APPLIED"));

		assertStatus(id, "CONFIRMED");
	}

	@Test
	@Story("Replay window")
	@DisplayName("A timestamp edited without re-signing returns 401 INVALID_SIGNATURE")
	void editedTimestampReturns401() {
		String id = pending();
		byte[] body = event("evt-1", id, lastPaymentId(), "SUCCEEDED");
		String signature = sign(now(), body);

		callback(body, offset(-1), signature).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));

		assertStatus(id, "PAYMENT_PENDING");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "abc", "12.5" })
	@Story("Replay window")
	@DisplayName("A missing or unparseable timestamp returns 401 INVALID_SIGNATURE")
	void missingOrBadTimestampReturns401(String timestamp) {
		String id = pending();
		byte[] body = event("evt-1", id, lastPaymentId(), "SUCCEEDED");
		// Signed over whatever was sent, so only the timestamp check can reject it.
		String sent = timestamp.isEmpty() ? null : timestamp;
		String signature = sign(sent == null ? now() : sent, body);

		callback(body, sent, signature).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));

		assertStatus(id, "PAYMENT_PENDING");
	}

	@RepeatedTest(20)
	@Story("Concurrency")
	@DisplayName("10 concurrent deliveries of the same event: applied exactly once")
	void concurrentDuplicatesApplyOnce() throws Exception {
		String id = pending();
		byte[] body = event("evt-1", id, lastPaymentId(), "SUCCEEDED");
		String ts = now();
		String signature = sign(ts, body);
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		CountDownLatch ready = new CountDownLatch(THREADS);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Response>> futures = new ArrayList<>();
			for (int i = 0; i < THREADS; i++) {
				futures.add(pool.submit(() -> {
					ready.countDown();
					assertThat(start.await(10, SECONDS)).isTrue();
					return callback(body, ts, signature);
				}));
			}
			assertThat(ready.await(10, SECONDS)).isTrue();
			start.countDown();

			List<String> results = new ArrayList<>();
			for (Future<Response> f : futures) {
				Response r = f.get(10, SECONDS);
				assertThat(r.statusCode()).isEqualTo(200);
				results.add(r.path("result"));
			}

			assertThat(results).filteredOn("APPLIED"::equals).hasSize(1);
			assertThat(results).filteredOn("DUPLICATE"::equals).hasSize(THREADS - 1);
			assertStatus(id, "CONFIRMED");
		}
		finally {
			pool.shutdownNow();
			assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
		}
	}

	private String pending() {
		String id = createHeld();
		pay(id, VALID).then().statusCode(201);
		return id;
	}

	private String offset(long seconds) {
		return String.valueOf(clock.instant().getEpochSecond() + seconds);
	}
}
