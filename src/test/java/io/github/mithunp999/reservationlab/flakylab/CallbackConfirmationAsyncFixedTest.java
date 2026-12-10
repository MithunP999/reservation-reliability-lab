package io.github.mithunp999.reservationlab.flakylab;

import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;
import org.wiremock.spring.InjectWireMock;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.UniformDistribution;

import io.github.mithunp999.reservationlab.support.ApiTestSupport;
import io.github.mithunp999.reservationlab.support.EchoPaymentIdAndSign;
import io.qameta.allure.Feature;

/**
 * Case 3, async, fixed: poll what a client can observe ({@code GET /bookings/{id}}) until it is CONFIRMED, with a
 * timeout, instead of guessing how long the callback takes. Same 0-200ms delay as the flaky version.
 */
@Feature("Flaky-test lab")
@DisplayName("Flaky lab, fixed: async")
@EnableWireMock(@ConfigureWireMock(name = "payment-gateway", baseUrlProperties = "gateway.base-url",
		extensions = EchoPaymentIdAndSign.class))
class CallbackConfirmationAsyncFixedTest extends ApiTestSupport {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";

	@InjectWireMock("payment-gateway")
	WireMockServer wireMock;

	@Test
	@DisplayName("CONFIRMED once the delayed callback lands (Awaitility polls GET /bookings/{id})")
	void confirmedAfterCallback() {
		String id = createHeld();
		stubChargeWithCallbackWithin200ms(id);

		pay(id, VALID).then().statusCode(201);

		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertStatus(id, "CONFIRMED"));
	}

	private void stubChargeWithCallbackWithin200ms(String bookingId) {
		EchoPaymentIdAndSign.secret = webhookSecret;
		String json = new String(event("evt-" + bookingId, bookingId, EchoPaymentIdAndSign.PAYMENT_ID, "SUCCEEDED"),
				StandardCharsets.UTF_8);
		String url = "http://localhost:" + port + "/webhooks/payment-gateway";
		wireMock.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/charges"))
				.willReturn(WireMock.aResponse().withStatus(201).withHeader("Content-Type", "application/json")
						.withBody("""
								{"gatewayRef": "gw-1", "status": "PENDING"}"""))
				.withServeEventListener("webhook", EchoPaymentIdAndSign.callback(url, now(), json)
						.withDelay(new UniformDistribution(0, 200))));
	}
}
