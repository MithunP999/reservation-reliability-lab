package io.github.mithunp999.reservationlab.flakylab;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Tag;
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
 * Case 3, async. Deliberately flaky: lab only. The gateway calls back 0-200ms after the charge, and the test guesses
 * with a fixed sleep, so it is right about half the time. Fixed version: {@link CallbackConfirmationAsyncFixedTest}.
 */
// Quarantine example (see docs/flaky-lab.md). Quarantined:
// https://github.com/MithunP999/reservation-reliability-lab/issues/24, expires 2027-03-31.
// Fixed version: CallbackConfirmationAsyncFixedTest. Fix or delete by the expiry date.
@Tag("flaky-lab")
@Tag("quarantine")
@Feature("Flaky-test lab")
@DisplayName("Flaky lab: async")
@EnableWireMock(@ConfigureWireMock(name = "payment-gateway", baseUrlProperties = "gateway.base-url",
		extensions = EchoPaymentIdAndSign.class))
class CallbackConfirmationAsyncFlakyTest extends ApiTestSupport {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";

	@InjectWireMock("payment-gateway")
	WireMockServer wireMock;

	@RepeatedTest(10)
	@DisplayName("CONFIRMED right after the charge, guessing the callback's delay with a sleep")
	void confirmedAfterCallback() throws InterruptedException {
		String id = createHeld();
		stubChargeWithCallbackWithin200ms(id);

		pay(id, VALID).then().statusCode(201);

		Thread.sleep(100); // "the callback is usually there by now"
		assertStatus(id, "CONFIRMED");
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
