package io.github.mithunp999.reservationlab.webhook;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;
import org.wiremock.spring.InjectWireMock;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.RequestMethod;

import io.github.mithunp999.reservationlab.booking.BookingStatus;
import io.github.mithunp999.reservationlab.booking.InMemoryBookingRepository;
import io.github.mithunp999.reservationlab.support.ApiTestSupport;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;

import org.wiremock.webhooks.WebhookDefinition;
import org.wiremock.webhooks.Webhooks;

/** Real {@link io.github.mithunp999.reservationlab.gateway.HttpPaymentGateway}; WireMock charges and calls back. */
@Feature("Gateway callbacks")
@DisplayName("Gateway callbacks end to end")
@EnableWireMock(@ConfigureWireMock(name = "payment-gateway", baseUrlProperties = "gateway.base-url"))
class GatewayCallbackEndToEndTest extends ApiTestSupport {

	private static final String VALID = """
			{"amountMinor": 150000, "currency": "INR"}""";

	@InjectWireMock("payment-gateway")
	WireMockServer wireMock;

	@MockitoSpyBean
	ProcessedEvents processedEvents;

	@MockitoSpyBean
	InMemoryBookingRepository repository;

	@Value("${gateway.webhook-secret}")
	String secret;

	@Test
	@Story("End to end")
	@DisplayName("Charge 201, the gateway delivers SUCCEEDED twice: CONFIRMED, applied once")
	void callbackDeliveredTwiceConfirmsOnce() {
		String id = createHeld();
		String json = """
				{"eventId": "evt-e2e", "reference": "%s", "gatewayRef": "gw-1", "status": "SUCCEEDED"}""".formatted(id);
		String signature = WebhookSignature.sign(json.getBytes(StandardCharsets.UTF_8), secret);
		String url = "http://localhost:" + port + "/webhooks/payment-gateway";
		wireMock.stubFor(WireMock.post(WireMock.urlEqualTo("/v1/charges"))
				.willReturn(WireMock.aResponse().withStatus(201).withHeader("Content-Type", "application/json")
						.withBody("""
								{"gatewayRef": "gw-1", "status": "PENDING"}"""))
				.withServeEventListener("webhook", callback(url, signature, json))
				.withServeEventListener("webhook", callback(url, signature, json)));

		pay(id, VALID, "key-1").then().statusCode(201);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			verify(processedEvents, times(2)).claim("evt-e2e");
			assertStatus(id, "CONFIRMED");
		});
		verify(repository, times(1)).replace(any(), argThat(b -> b.status() == BookingStatus.CONFIRMED));
	}

	private static WebhookDefinition callback(String url, String signature, String json) {
		return Webhooks.webhook().withMethod(RequestMethod.POST).withUrl(url)
				.withHeader("Content-Type", "application/json").withHeader("X-Gateway-Signature", signature)
				.withBody(json);
	}
}
