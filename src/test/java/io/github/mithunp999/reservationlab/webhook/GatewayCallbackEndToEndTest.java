package io.github.mithunp999.reservationlab.webhook;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;
import org.wiremock.spring.InjectWireMock;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;

import io.github.mithunp999.reservationlab.booking.BookingRepository;
import io.github.mithunp999.reservationlab.booking.BookingStatus;
import io.github.mithunp999.reservationlab.support.ApiTestSupport;
import io.github.mithunp999.reservationlab.support.EchoPaymentIdAndSign;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;

/** Real {@link io.github.mithunp999.reservationlab.gateway.HttpPaymentGateway}; WireMock charges and calls back. */
@Feature("Gateway callbacks")
@DisplayName("Gateway callbacks end to end")
@EnableWireMock(@ConfigureWireMock(name = "payment-gateway", baseUrlProperties = "gateway.base-url",
		extensions = EchoPaymentIdAndSign.class))
class GatewayCallbackEndToEndTest extends ApiTestSupport {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";

	@InjectWireMock("payment-gateway")
	WireMockServer wireMock;

	@MockitoSpyBean
	ProcessedEvents processedEvents;

	@MockitoSpyBean
	BookingRepository repository;

	@Test
	@Story("End to end")
	@DisplayName("Charge 201, the gateway delivers SUCCEEDED twice: CONFIRMED, applied once")
	void callbackDeliveredTwiceConfirmsOnce() {
		String id = createHeld();
		// The payment id is only known once the charge arrives: EchoPaymentIdAndSign fills it in and signs.
		byte[] body = event("evt-e2e", id, EchoPaymentIdAndSign.PAYMENT_ID, "SUCCEEDED");
		// The test clock does not move, so this timestamp is still fresh when WireMock delivers.
		String timestamp = now();
		EchoPaymentIdAndSign.secret = webhookSecret;
		String url = "http://localhost:" + port + "/webhooks/payment-gateway";
		String json = new String(body, StandardCharsets.UTF_8);
		wireMock.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/charges"))
				.willReturn(WireMock.aResponse().withStatus(201).withHeader("Content-Type", "application/json")
						.withBody("""
								{"gatewayRef": "gw-1", "status": "PENDING"}"""))
				.withServeEventListener("webhook", EchoPaymentIdAndSign.callback(url, timestamp, json))
				.withServeEventListener("webhook", EchoPaymentIdAndSign.callback(url, timestamp, json)));

		pay(id, VALID, "key-1").then().statusCode(201);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			verify(processedEvents, times(2)).claim("evt-e2e");
			assertStatus(id, "CONFIRMED");
		});
		verify(repository, times(1)).replaceIfClaimedBy(any(), argThat(b -> b.status() == BookingStatus.CONFIRMED));
	}

	@Test
	@Story("Apply once")
	@DisplayName("Applying fails after the event is claimed: 500, and the redelivery is applied")
	void failedApplyRollsBackTheEventClaim() {
		String id = createHeld();
		wireMock.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/charges"))
				.willReturn(WireMock.aResponse().withStatus(201).withHeader("Content-Type", "application/json")
						.withBody("""
								{"gatewayRef": "gw-1", "status": "PENDING"}""")));
		String paymentId = pay(id, VALID, "key-1").then().statusCode(201).extract().path("paymentId");
		byte[] body = event("evt-1", id, paymentId, "SUCCEEDED");
		doThrow(new IllegalStateException("simulated failure")).doCallRealMethod().when(repository)
				.replaceIfClaimedBy(any(), argThat(b -> b != null && b.status() == BookingStatus.CONFIRMED));

		signedCallback(body).then().statusCode(500);
		assertStatus(id, "PAYMENT_PENDING");

		signedCallback(body).then().statusCode(200).body("result", equalTo("APPLIED"));
		assertStatus(id, "CONFIRMED");
	}
}
