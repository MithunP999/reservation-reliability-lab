package io.github.mithunp999.reservationlab.webhook;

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

	public WebhookController(WebhookService service, JsonMapper mapper, Validator validator,
			GatewayProperties properties) {
		this.service = service;
		this.mapper = mapper;
		this.validator = validator;
		this.secret = properties.webhookSecret();
	}

	/** Raw bytes in: the signature covers exactly what was sent, so verify first and parse after. */
	@PostMapping("/webhooks/payment-gateway")
	Map<String, WebhookService.Outcome> receive(@RequestBody byte[] body,
			@RequestHeader(name = "X-Gateway-Signature", required = false) String signature) {
		if (!WebhookSignature.isValid(body, signature, secret)) {
			throw new ApiProblemException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE",
					"Missing or invalid X-Gateway-Signature");
		}
		return Map.of("result", service.handle(parse(body)));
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
