package io.github.mithunp999.reservationlab.webhook;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** {@code X-Gateway-Signature: sha256=<lowercase hex of HMAC-SHA256(raw body, secret)>}. */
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

	
	public static boolean isValid(byte[] body, String header, String secret) {
		if(header == null ){
			return false;
		}
		byte[] expected = sign(body,secret).getBytes(StandardCharsets.UTF_8);
		byte[] actual = header.getBytes(StandardCharsets.UTF_8);
		return MessageDigest.isEqual(expected,actual);
	}
}
