package io.github.mithunp999.reservationlab.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.qameta.allure.Feature;
import io.qameta.allure.Story;

@Feature("Gateway callbacks")
@DisplayName("Webhook timestamp freshness")
class WebhookSignatureTest {

	private static final long NOW = 1_000_000;
	private static final Instant NOW_INSTANT = Instant.ofEpochSecond(NOW);
	private static final Duration TOLERANCE = Duration.ofSeconds(300);

	@ParameterizedTest
	@ValueSource(longs = { 0, -1, 1, -300, 300 })
	@Story("Replay window")
	@DisplayName("Within 300s of now, past or future, inclusive, is fresh")
	void withinToleranceIsFresh(long offset) {
		assertThat(WebhookSignature.isFresh(NOW + offset, NOW_INSTANT, TOLERANCE)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(longs = { -301, 301, -86_400, 86_400 })
	@Story("Replay window")
	@DisplayName("More than 300s from now, past or future, is stale")
	void beyondToleranceIsStale(long offset) {
		assertThat(WebhookSignature.isFresh(NOW + offset, NOW_INSTANT, TOLERANCE)).isFalse();
	}

	@Test
	@Story("Replay window")
	@DisplayName("The tolerance is a parameter, not a constant")
	void customTolerance() {
		Duration tolerance = Duration.ofSeconds(10);

		assertThat(WebhookSignature.isFresh(NOW + 10, NOW_INSTANT, tolerance)).isTrue();
		assertThat(WebhookSignature.isFresh(NOW - 10, NOW_INSTANT, tolerance)).isTrue();
		assertThat(WebhookSignature.isFresh(NOW + 11, NOW_INSTANT, tolerance)).isFalse();
		assertThat(WebhookSignature.isFresh(NOW - 11, NOW_INSTANT, tolerance)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(longs = { Long.MAX_VALUE, Long.MIN_VALUE })
	@Story("Replay window")
	@DisplayName("Extreme timestamps are stale, not an exception (which would be a 500)")
	void extremeTimestampsAreStale(long timestamp) {
		assertThat(WebhookSignature.isFresh(timestamp, NOW_INSTANT, TOLERANCE)).isFalse();
	}
}
