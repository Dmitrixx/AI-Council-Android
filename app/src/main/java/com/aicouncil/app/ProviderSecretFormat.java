package com.aicouncil.app;

/**
 * Pure parser for the two historical AES-GCM formats used by AI Council settings.
 * It never decodes or exposes secret material.
 */
public final class ProviderSecretFormat {
    public enum Kind {
        EMPTY,
        LEGACY_PLAINTEXT,
        SETTINGS_AES_GCM,
        COUNCIL_AES_GCM_PACKED,
        MALFORMED
    }

    private ProviderSecretFormat() { }

    public static Kind detect(String stored) {
        if (stored == null || stored.isEmpty()) return Kind.EMPTY;
        if (!stored.startsWith("enc:")) return Kind.LEGACY_PLAINTEXT;

        String payload = stored.substring(4);
        if (payload.isEmpty()) return Kind.MALFORMED;
        int separator = payload.indexOf(':');
        if (separator < 0) return Kind.COUNCIL_AES_GCM_PACKED;
        if (separator == 0 || separator == payload.length() - 1
                || payload.indexOf(':', separator + 1) >= 0) {
            return Kind.MALFORMED;
        }
        return Kind.SETTINGS_AES_GCM;
    }
}
