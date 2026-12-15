package com.aicouncil.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class ProviderSecretFormatTest {
    @Test
    public void detectsEmptyAndLegacyPlaintext() {
        assertEquals(ProviderSecretFormat.Kind.EMPTY, ProviderSecretFormat.detect(""));
        assertEquals(ProviderSecretFormat.Kind.EMPTY, ProviderSecretFormat.detect(null));
        assertEquals(ProviderSecretFormat.Kind.LEGACY_PLAINTEXT,
                ProviderSecretFormat.detect("legacy-token-value"));
    }

    @Test
    public void detectsMainActivitySettingsFormat() {
        assertEquals(ProviderSecretFormat.Kind.SETTINGS_AES_GCM,
                ProviderSecretFormat.detect("enc:AAAAAAAAAAAAAAAA:BBBBBBBBBBBBBBBBBBBBBB=="));
    }

    @Test
    public void detectsCouncilCryptoPackedFormat() {
        assertEquals(ProviderSecretFormat.Kind.COUNCIL_AES_GCM_PACKED,
                ProviderSecretFormat.detect("enc:AAAAAAAAAAAAAAAAAAAAAA=="));
    }

    @Test
    public void rejectsMalformedEncryptedValues() {
        assertEquals(ProviderSecretFormat.Kind.MALFORMED, ProviderSecretFormat.detect("enc:"));
        assertEquals(ProviderSecretFormat.Kind.MALFORMED, ProviderSecretFormat.detect("enc::cipher"));
        assertEquals(ProviderSecretFormat.Kind.MALFORMED, ProviderSecretFormat.detect("enc:iv:"));
        assertEquals(ProviderSecretFormat.Kind.MALFORMED, ProviderSecretFormat.detect("enc:iv:cipher:extra"));
    }

    @Test
    public void decodesLegacyPlaintextInMemoryWithoutEchoingItFromToString() {
        String token = "legacy-token-value";
        ProviderSecretCodec.DecodeResult result = ProviderSecretCodec.decode(token);
        assertTrue(result.isReadable());
        assertTrue(result.isLegacyPlaintext());
        assertEquals(token, result.value());
        assertFalse(result.toString().contains(token));
    }

    @Test
    public void encryptedSettingsFormatsAreNotMistakenForPlaintext() {
        assertFalse(ProviderSecretCodec.decode("enc:AAAAAAAAAAAAAAAA:BBBBBBBBBBBBBBBBBBBBBB==")
                .isLegacyPlaintext());
        assertFalse(ProviderSecretCodec.decode("enc:AAAAAAAAAAAAAAAAAAAAAA==")
                .isLegacyPlaintext());
    }

    @Test
    public void noSecretMaterialIsPresentInFormatDescription() {
        String stored = "legacy-token-value";
        ProviderSecretFormat.Kind kind = ProviderSecretFormat.detect(stored);
        assertEquals(ProviderSecretFormat.Kind.LEGACY_PLAINTEXT, kind);
        // The format detector returns only a category, never the original input.
        assertFalse(kind.toString().contains(stored));
    }
}
