package com.smarthiring.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class ApiKeyAuthenticator {
    public static final String API_KEY_HEADER = "X-API-Key";

    private final boolean enabled;
    private final byte[] expectedKeyBytes;

    public ApiKeyAuthenticator(boolean enabled, String configuredApiKey) {
        this.enabled = enabled;
        if (configuredApiKey == null || configuredApiKey.isBlank()) {
            this.expectedKeyBytes = new byte[0];
        } else {
            this.expectedKeyBytes = configuredApiKey.getBytes(StandardCharsets.UTF_8);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isAuthorized(String providedKey) {
        if (!enabled) {
            return true;
        }
        if (expectedKeyBytes.length == 0 || providedKey == null || providedKey.isBlank()) {
            return false;
        }
        byte[] providedBytes = providedKey.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedKeyBytes, providedBytes);
    }

    public static String redact(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return "<missing>";
        }
        return "<redacted:" + rawKey.length() + ">";
    }
}
