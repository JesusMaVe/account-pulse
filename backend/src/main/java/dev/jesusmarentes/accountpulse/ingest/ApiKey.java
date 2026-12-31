package dev.jesusmarentes.accountpulse.ingest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

/** An active key. Its permission is either ingestion (public) or import (server only). */
public record ApiKey(UUID id, UUID workspaceId, boolean isImport, Set<String> allowedOrigins) {

	public static final int PREFIX_LENGTH = 12;

	/** The key has 256 random bits, so a plain SHA-256 is enough: there is nothing to guess. */
	public static byte[] hash(String key) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public static String generate(boolean isImport) {
		byte[] random = new byte[32];
		new SecureRandom().nextBytes(random);
		return (isImport ? "imp_" : "pub_") + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
	}
}
