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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

@Feature("Gateway callbacks")
@DisplayName("Gateway callbacks")
class GatewayCallbackApiTest extends ApiTestBase {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";
	private static final Duration PAST_HOLD = Duration.ofMinutes(11);
	private static final int THREADS = 10;

	@Value("${gateway.webhook-secret}")
	String secret;

	@Test
	@Story("Apply once")
	@DisplayName("SUCCEEDED confirms the booking; the same event again is a 200 duplicate")
	void succeededConfirmsAndDuplicateIsIgnored() {
		String id = pending();
		byte[] body = event("evt-1", id, "SUCCEEDED");

		callback(body, sign(body)).then().statusCode(200).body("result", equalTo("APPLIED"));
		assertStatus(id, "CONFIRMED");

		callback(body, sign(body)).then().statusCode(200).body("result", equalTo("DUPLICATE"));
		assertStatus(id, "CONFIRMED");
	}

	@Test
	@Story("Hold passed")
	@DisplayName("SUCCEEDED after the hold has passed still confirms: the money moved")
	void succeededAfterHoldPassedConfirms() {
		String id = pending();
		clock.advance(PAST_HOLD);
		byte[] body = event("evt-1", id, "SUCCEEDED");

		callback(body, sign(body)).then().statusCode(200).body("result", equalTo("APPLIED"));

		assertStatus(id, "CONFIRMED");
	}

	@Test
	@Story("Hold passed")
	@DisplayName("FAILED after the hold has passed: the next GET shows EXPIRED")
	void failedAfterHoldPassedExpires() {
		String id = pending();
		clock.advance(PAST_HOLD);
		byte[] body = event("evt-1", id, "FAILED");

		callback(body, sign(body)).then().statusCode(200).body("result", equalTo("APPLIED"));

		assertStatus(id, "EXPIRED");
	}

	@Test
	@Story("Signature")
	@DisplayName("Missing or wrong signature returns 401 and leaves the booking alone")
	void badSignatureReturns401() {
		String id = pending();
		byte[] succeeded = event("evt-1", id, "SUCCEEDED");
		byte[] failed = event("evt-1", id, "FAILED");

		callback(succeeded, null).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));
		// Signed for one body, sent with another: a tampered status.
		callback(failed, sign(succeeded)).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));

		assertStatus(id, "PAYMENT_PENDING");
	}

	@Test
	@Story("Signature")
	@DisplayName("The signature is checked before the body: an unsigned malformed body returns 401")
	void unsignedMalformedBodyReturns401() {
		byte[] body = "not json".getBytes(StandardCharsets.UTF_8);

		callback(body, null).then().statusCode(401).body("code", equalTo("INVALID_SIGNATURE"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "not json", """
			{"eventId": "evt-1", "reference": "%s", "status": "SUCCEEDED"}""", """
			{"eventId": "evt-1", "reference": "%s", "gatewayRef": "gw-1", "status": "MAYBE"}""" })
	@Story("Validation")
	@DisplayName("A signed but invalid body returns 400")
	void signedInvalidBodyReturns400(String template) {
		String id = pending();
		byte[] body = template.formatted(id).getBytes(StandardCharsets.UTF_8);

		callback(body, sign(body)).then().statusCode(400).body("code", equalTo("VALIDATION_FAILED"));

		assertStatus(id, "PAYMENT_PENDING");
	}

	@Test
	@Story("Unknown booking")
	@DisplayName("A signed event for an unknown booking returns 404")
	void unknownReferenceReturns404() {
		byte[] body = event("evt-1", UUID.randomUUID().toString(), "SUCCEEDED");

		callback(body, sign(body)).then().statusCode(404).body("code", equalTo("BOOKING_NOT_FOUND"));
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
		byte[] body = event("evt-1", id, "SUCCEEDED");

		callback(body, sign(body)).then().statusCode(200).body("result", equalTo("IGNORED"));

		assertStatus(id, status);
	}

	@RepeatedTest(20)
	@Story("Concurrency")
	@DisplayName("10 concurrent deliveries of the same event: applied exactly once")
	void concurrentDuplicatesApplyOnce() throws Exception {
		String id = pending();
		byte[] body = event("evt-1", id, "SUCCEEDED");
		String signature = sign(body);
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		CountDownLatch ready = new CountDownLatch(THREADS);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Response>> futures = new ArrayList<>();
			for (int i = 0; i < THREADS; i++) {
				futures.add(pool.submit(() -> {
					ready.countDown();
					assertThat(start.await(10, SECONDS)).isTrue();
					return callback(body, signature);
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

	private static byte[] event(String eventId, String reference, String status) {
		return """
				{"eventId": "%s", "reference": "%s", "gatewayRef": "gw-1", "status": "%s"}"""
				.formatted(eventId, reference, status).getBytes(StandardCharsets.UTF_8);
	}

	private String sign(byte[] body) {
		return WebhookSignature.sign(body, secret);
	}

	private static Response callback(byte[] body, String signature) {
		RequestSpecification request = given().contentType(ContentType.JSON).body(body);
		if (signature != null) {
			request.header("X-Gateway-Signature", signature);
		}
		return request.post("/webhooks/payment-gateway");
	}
}
