package io.github.mithunp999.reservationlab.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.mithunp999.reservationlab.support.ApiTestBase;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import io.restassured.response.Response;

/** A 503 leaves the key RETRYABLE; a gateway callback then settles the booking before the client retries. */
@Feature("Idempotency")
@DisplayName("Retry after a gateway callback")
class ResumeAfterCallbackApiTest extends ApiTestBase {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";
	private static final String KEY = "key-1";

	private String id;

	@BeforeEach
	void payThenGatewayFails() {
		id = createHeld();
		gateway.failNext(1);
		pay(id, VALID, KEY).then().statusCode(503).body("code", equalTo("GATEWAY_UNAVAILABLE"));
		assertStatus(id, "PAYMENT_PENDING");
	}

	@Test
	@Story("Resume after callback")
	@DisplayName("SUCCEEDED callback, then a retry with the same key: 201 without charging again")
	void succeededCallbackThenRetryReturns201WithoutCharging() {
		callback("SUCCEEDED");

		Response retry = pay(id, VALID, KEY);

		retry.then().statusCode(201).header("Idempotent-Replayed", nullValue()).body("gatewayRef", equalTo("gw-1"))
				.body("bookingId", equalTo(id));
		assertStatus(id, "CONFIRMED");
		assertThat(gateway.calls()).hasSize(1);
		assertReplayIdentical(retry);
	}

	@Test
	@Story("Resume after callback")
	@DisplayName("FAILED callback, then a retry with the same key: 402 without charging again")
	void failedCallbackThenRetryReturns402WithoutCharging() {
		callback("FAILED");

		Response retry = pay(id, VALID, KEY);

		retry.then().statusCode(402).header("Idempotent-Replayed", nullValue()).body("code",
				equalTo("PAYMENT_DECLINED"));
		assertStatus(id, "HELD");
		assertThat(gateway.calls()).hasSize(1);
		assertReplayIdentical(retry);
	}

	@Test
	@Story("Resume after callback")
	@DisplayName("FAILED callback, the hold expires, then a retry with the same key: 409 without charging again")
	void failedCallbackThenExpiryThenRetryReturns409WithoutCharging() {
		callback("FAILED");
		clock.advance(Duration.ofMinutes(11));

		Response retry = pay(id, VALID, KEY);

		retry.then().statusCode(409).header("Idempotent-Replayed", nullValue()).body("code",
				equalTo("ILLEGAL_TRANSITION"));
		assertStatus(id, "EXPIRED");
		assertThat(gateway.calls()).hasSize(1);
		assertReplayIdentical(retry);
	}

	@Test
	@Story("Resume after callback")
	@DisplayName("FAILED callback, another key pays, then a retry with the same key: "
			+ "402 without charging, the other key keeps the booking")
	void failedCallbackThenAnotherKeyPaysThenRetryReturns402() {
		callback("FAILED");
		String other = pay(id, VALID, "key-2").then().statusCode(201).extract().path("paymentId");

		Response retry = pay(id, VALID, KEY);

		retry.then().statusCode(402).body("code", equalTo("PAYMENT_DECLINED"));
		assertStatus(id, "PAYMENT_PENDING");
		assertThat(storedBooking(id).claimedBy()).hasToString(other);
		assertThat(gateway.calls()).hasSize(2);
	}

	private void callback(String status) {
		signedCallback(event("evt-1", id, lastPaymentId(), status)).then().statusCode(200)
				.body("result", equalTo("APPLIED"));
	}

	/** The retry finished the key: the same key again replays the same response and still never charges. */
	private void assertReplayIdentical(Response retry) {
		Response replay = pay(id, VALID, KEY);

		replay.then().statusCode(retry.statusCode()).header("Idempotent-Replayed", equalTo("true"));
		assertThat(replay.asString()).isEqualTo(retry.asString());
		assertThat(gateway.calls()).hasSize(1);
	}
}
