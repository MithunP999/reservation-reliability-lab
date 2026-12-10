package io.github.mithunp999.reservationlab.support;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.wiremock.webhooks.WebhookDefinition;
import org.wiremock.webhooks.WebhookTransformer;
import org.wiremock.webhooks.Webhooks;

import com.github.tomakehurst.wiremock.http.RequestMethod;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

import io.github.mithunp999.reservationlab.webhook.WebhookSignature;

/**
 * Our fake gateway's side of the contract: echo the merchant reference (paymentId) from the charge request in the
 * callback, then sign it as a real gateway would. Register with {@code @ConfigureWireMock(extensions = ...)}.
 */
public class EchoPaymentIdAndSign implements WebhookTransformer {

	/** Put this in the callback body where the charge's paymentId goes. */
	public static final String PAYMENT_ID = "{paymentId}";
	private static final Pattern CHARGE_PAYMENT_ID = Pattern.compile("\"paymentId\"\s*:\s*\"([^\"]+)\"");

	public static volatile String secret;

	/** A POST of {@code json} to {@code url}, with the timestamp header; the signature is added on delivery. */
	public static WebhookDefinition callback(String url, String timestamp, String json) {
		return Webhooks.webhook().withMethod(RequestMethod.POST).withUrl(url)
				.withHeader("Content-Type", "application/json").withHeader("X-Gateway-Timestamp", timestamp)
				.withBody(json);
	}

	@Override
	public WebhookDefinition transform(ServeEvent serveEvent, WebhookDefinition webhook) {
		Matcher charge = CHARGE_PAYMENT_ID.matcher(serveEvent.getRequest().getBodyAsString());
		if (!charge.find()) {
			throw new IllegalStateException("Charge request has no paymentId");
		}
		String body = webhook.getBody().replace(PAYMENT_ID, charge.group(1));
		String timestamp = webhook.getHeaders().getHeader("X-Gateway-Timestamp").firstValue();
		return webhook.withBody(body).withHeader("X-Gateway-Signature", WebhookSignature
				.sign(WebhookSignature.payload(timestamp, body.getBytes(StandardCharsets.UTF_8)), secret));
	}
}
