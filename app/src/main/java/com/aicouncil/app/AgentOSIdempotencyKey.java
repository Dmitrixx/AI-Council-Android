package com.aicouncil.app;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/** Stable per-run-step idempotency key for read-only background tool calls. */
public final class AgentOSIdempotencyKey {
    private AgentOSIdempotencyKey() { }

    public static String create(String toolName, int stepIndex, String argumentsJson) {
        String tool = toolName == null ? "" : toolName.trim();
        if (tool.isEmpty()) throw new IllegalArgumentException("toolName");
        int step = Math.max(0, stepIndex);
        String arguments = argumentsJson == null ? "{}" : argumentsJson;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((tool + "\n" + step + "\n" + arguments).getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder(tool).append('-').append(step).append('-');
            for (int i = 0; i < 12; i++) {
                value.append(String.format(Locale.ROOT, "%02x", digest[i] & 0xff));
            }
            return value.toString();
        } catch (Exception unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }
}
