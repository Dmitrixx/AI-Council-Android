package com.aicouncil.app;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Read-only compatibility decoder for existing API-key storage formats.
 *
 * Provider slots use MainActivity's "enc:<base64 IV>:<base64 ciphertext>" format.
 * Agent settings use CouncilCrypto's "enc:<base64(IV+ciphertext)>" format.
 * Both formats use the existing AICouncilKeyV4 Android Keystore alias.
 */
public final class ProviderSecretCodec {
    private static final String KEY_ALIAS = "AICouncilKeyV4";

    public static final class DecodeResult {
        private final String value;
        private final ProviderSecretFormat.Kind kind;
        private final boolean readable;

        private DecodeResult(String value, ProviderSecretFormat.Kind kind, boolean readable) {
            this.value = value == null ? "" : value;
            this.kind = kind;
            this.readable = readable;
        }

        public String value() { return value; }
        public ProviderSecretFormat.Kind kind() { return kind; }
        public boolean isReadable() { return readable; }
        public boolean isLegacyPlaintext() {
            return kind == ProviderSecretFormat.Kind.LEGACY_PLAINTEXT;
        }

        @Override public String toString() {
            return "DecodeResult{kind=" + kind + ", readable=" + readable
                    + ", value=<redacted>}";
        }
    }

    private ProviderSecretCodec() { }

    public static DecodeResult decode(String stored) {
        ProviderSecretFormat.Kind kind = ProviderSecretFormat.detect(stored);
        if (kind == ProviderSecretFormat.Kind.EMPTY) {
            return new DecodeResult("", kind, true);
        }
        if (kind == ProviderSecretFormat.Kind.LEGACY_PLAINTEXT) {
            // Older builds could temporarily store a key before the next save encrypted it.
            // Keep it usable in memory, but never write it back from this read-only path.
            return new DecodeResult(stored, kind, true);
        }
        if (kind == ProviderSecretFormat.Kind.MALFORMED) {
            return new DecodeResult("", kind, false);
        }
        try {
            if (kind == ProviderSecretFormat.Kind.COUNCIL_AES_GCM_PACKED) {
                String payload = stored.substring(4);
                String plain = CouncilCrypto.decrypt(payload);
                if (plain.equals(payload)) return new DecodeResult("", kind, false);
                return new DecodeResult(plain, kind, true);
            }

            String[] parts = stored.substring(4).split(":", 2);
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] ciphertext = Base64.decode(parts[1], Base64.NO_WRAP);
            if (iv.length != 12 || ciphertext.length < 16) {
                return new DecodeResult("", kind, false);
            }

            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (!keyStore.containsAlias(KEY_ALIAS)) {
                return new DecodeResult("", kind, false);
            }
            KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
            if (!(entry instanceof KeyStore.SecretKeyEntry)) {
                return new DecodeResult("", kind, false);
            }
            SecretKey key = ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            String plain = new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
            return new DecodeResult(plain, kind, true);
        } catch (Exception unreadable) {
            // Do not return ciphertext or exception details to UI/logs.
            return new DecodeResult("", kind, false);
        }
    }
}
