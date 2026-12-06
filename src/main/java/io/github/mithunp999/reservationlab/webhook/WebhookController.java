package io.github.mithunp999.reservationlab.webhook;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import io.github.mithunp999.reservationlab.common.ApiProblemException;
import io.github.mithunp999.reservationlab.gateway.GatewayProperties;
import jakarta.validation.Validator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@RestController
public class WebhookController {

	private final WebhookService service;
	private final JsonMapper mapper;
	private final Validator validator;
	private final String secret;
	private final Duration tolerance;
	private final Clock clock;

	public WebhookController(WebhookService service, JsonMapper mapper, Validator validator,
			GatewayProperties properties, Clock clock) {
		this.service = service;
		this.mapper = mapper;
		this.validator = validator;
		this.secret = properties.webhookSecret();
		this.tolerance = properties.webhookTolerance();
		this.clock = clock;
	}

	/**
	 * Raw bytes in: the signature covers exactly what was sent (timestamp and body), so verify first and parse after.
	 * The timestamp is signed, so it is only trusted for the freshness check once the signature holds.
	 */
	@PostMapping("/webhooks/payment-gateway")
	Map<String, WebhookService.Outcome> receive(@RequestBody byte[] body,
			@RequestHeader(name = "X-Gateway-Signature", required = false) String signature,
			@RequestHeader(name = "X-Gateway-Timestamp", required = false) String timestamp) {
		long seconds = parseTimestamp(timestamp);
		if (!WebhookSignature.isValid(WebhookSignature.payload(timestamp, body), signature, secret)) {
			throw invalidSignature();
		}
		if (!WebhookSignature.isFresh(seconds, clock.instant(), tolerance)) {
			throw new ApiProblemException(HttpStatus.UNAUTHORIZED, "STALE_EVENT",
					"X-Gateway-Timestamp is outside the allowed window");
		}
		return Map.of("result", service.handle(parse(body)));
	}

	private static long parseTimestamp(String timestamp) {
		if (timestamp == null) {
			throw invalidSignature();
		}
		try {
			return Long.parseLong(timestamp);
		}
		catch (NumberFormatException e) {
			throw invalidSignature();
		}
	}

	private static ApiProblemException invalidSignature() {
		return new ApiProblemException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE",
				"Missing or invalid X-Gateway-Signature or X-Gateway-Timestamp");
	}

	private GatewayEvent parse(byte[] body) {
		GatewayEvent event;
		try {
			event = mapper.readValue(body, GatewayEvent.class);
		}
		catch (JacksonException e) {
			throw invalid();
		}
		if (event == null || !validator.validate(event).isEmpty()) {
			throw invalid();
		}
		return event;
	}

	private static ApiProblemException invalid() {
		return new ApiProblemException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Callback body is invalid");
	}
}
