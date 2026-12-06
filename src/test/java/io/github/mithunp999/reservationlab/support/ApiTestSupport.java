package io.github.mithunp999.reservationlab.support;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import io.github.mithunp999.reservationlab.booking.InMemoryBookingRepository;
import io.github.mithunp999.reservationlab.payment.IdempotencyStore;
import io.github.mithunp999.reservationlab.webhook.ProcessedEvents;
import io.github.mithunp999.reservationlab.webhook.WebhookSignature;
import io.qameta.allure.restassured.AllureRestAssured;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Shared API test setup without a gateway double. Extend {@link ApiTestBase} for the fake gateway; extend this
 * directly only to hit the real HTTP gateway (WireMock).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestClockConfig.class)
public abstract class ApiTestSupport {

	@LocalServerPort
	protected int port;

	@Autowired
	protected MutableClock clock;

	@Autowired
	InMemoryBookingRepository bookings;

	@Autowired
	IdempotencyStore idempotencyStore;

	@Autowired
	ProcessedEvents processedEvents;

	@Value("${gateway.webhook-secret}")
	protected String webhookSecret;

	private static boolean allureFilterAdded;

	@BeforeEach
	void resetState() {
		RestAssured.port = port;
		// Register the Allure filter once for the whole JVM; adding it per test would stack
		// duplicate request/response attachments.
		if (!allureFilterAdded) {
			RestAssured.filters(new AllureRestAssured());
			allureFilterAdded = true;
		}
		clock.reset(TestClockConfig.START);
		bookings.deleteAll();
		idempotencyStore.clear();
		processedEvents.clear();
	}

	protected String createHeld() {
		return given().contentType(ContentType.JSON)
				.body(Map.of("eventId", "evt-1", "seats", 2, "customerEmail", "a@example.test"))
				.post("/bookings").then().statusCode(201).extract().path("id");
	}

	/** Pays with a fresh Idempotency-Key. */
	protected Response pay(String bookingId, String body) {
		return pay(bookingId, body, UUID.randomUUID().toString());
	}

	protected Response pay(String bookingId, String body, String idempotencyKey) {
		return given().contentType(ContentType.JSON).header("Idempotency-Key", idempotencyKey).body(body)
				.post("/bookings/{id}/payments", bookingId);
	}

	protected void assertStatus(String bookingId, String status) {
		given().get("/bookings/{id}", bookingId).then().statusCode(200).body("status", equalTo(status));
	}

	protected static byte[] event(String eventId, String reference, String status) {
		return """
				{"eventId": "%s", "reference": "%s", "gatewayRef": "gw-1", "status": "%s"}"""
				.formatted(eventId, reference, status).getBytes(StandardCharsets.UTF_8);
	}

	/** The test clock's now, as an X-Gateway-Timestamp value. */
	protected String now() {
		return String.valueOf(clock.instant().getEpochSecond());
	}

	protected String sign(String timestamp, byte[] body) {
		return WebhookSignature.sign(WebhookSignature.payload(timestamp, body), webhookSecret);
	}

	/** Signed with a fresh timestamp, as the gateway would send it. */
	protected Response signedCallback(byte[] body) {
		String timestamp = now();
		return callback(body, timestamp, sign(timestamp, body));
	}

	/** Sends only the headers that are not null. */
	protected static Response callback(byte[] body, String timestamp, String signature) {
		RequestSpecification request = given().contentType(ContentType.JSON).body(body);
		if (timestamp != null) {
			request.header("X-Gateway-Timestamp", timestamp);
		}
		if (signature != null) {
			request.header("X-Gateway-Signature", signature);
		}
		return request.post("/webhooks/payment-gateway");
	}
}
