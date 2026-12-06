package io.github.mithunp999.reservationlab.webhook;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * {@code X-Gateway-Signature: sha256=<lowercase hex of HMAC-SHA256(timestamp + "." + raw body, secret)>}, where the
 * timestamp is the {@code X-Gateway-Timestamp} header (unix epoch seconds). See {@link #payload}.
 */
public final class WebhookSignature {

	private WebhookSignature() {
	}

	public static String sign(byte[] body, String secret) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("HmacSHA256 unavailable", e);
		}
	}

	/** The signed bytes: the X-Gateway-Timestamp header exactly as sent, a dot, then the raw body. */
	public static byte[] payload(String timestamp, byte[] body) {
		byte[] prefix = (timestamp + ".").getBytes(StandardCharsets.UTF_8);
		byte[] out = Arrays.copyOf(prefix, prefix.length + body.length);
		System.arraycopy(body, 0, out, prefix.length, body.length);
		return out;
	}

	/** True when {@code timestampSeconds} is within {@code tolerance} of {@code now}, past or future, inclusive. */
	public static boolean isFresh(long timestampSeconds, Instant now, Duration tolerance) {
		long nowSeconds = now.getEpochSecond();
		long window = tolerance.toSeconds();
		return timestampSeconds >= nowSeconds - window && timestampSeconds <= nowSeconds + window;
	}

	public static boolean isValid(byte[] body, String header, String secret) {
		if(header == null ){
			return false;
		}
		byte[] expected = sign(body,secret).getBytes(StandardCharsets.UTF_8);
		byte[] actual = header.getBytes(StandardCharsets.UTF_8);
		return MessageDigest.isEqual(expected,actual);
	}
}
