package com.aicouncil.app;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AgentOSSettingsWriterStorageTest {
    @Test
    public void providerKeyIsEncryptedAndBlankEditPreservesExistingSecret() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        Context isolated = isolatedSettingsContext(app);
        SharedPreferences prefs = isolated.getSharedPreferences("settings", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();

        String secret = "test-provider-secret-1754";
        AgentOSSettingsWriter.saveProviderSlots(
                isolated,
                new String[]{"https://api.openai.com/v1", "", "", ""},
                new String[]{"gpt-test", "", "", ""},
                new String[]{"Основной эксперт", "Независимый эксперт", "Аудитор доказательств", "Координатор"},
                new boolean[]{false, false, false, false},
                new String[]{secret, "", "", ""},
                new boolean[]{false, false, false, false});

        String stored = prefs.getString("key0", "");
        assertNotNull(stored);
        assertTrue(stored.startsWith("enc:"));
        assertNotEquals(secret, stored);
        ProviderSecretCodec.DecodeResult decoded = ProviderSecretCodec.decode(stored);
        assertTrue(decoded.isReadable());
        assertEquals(secret, decoded.value());

        AgentOSSettingsWriter.saveProviderSlots(
                isolated,
                new String[]{"https://api.openai.com/v1", "", "", ""},
                new String[]{"gpt-test", "", "", ""},
                new String[]{"Основной эксперт", "Независимый эксперт", "Аудитор доказательств", "Координатор"},
                new boolean[]{false, false, false, false},
                new String[]{"", "", "", ""},
                new boolean[]{false, false, false, false});
        assertEquals("Blank field must preserve the saved encrypted key", stored, prefs.getString("key0", ""));

        AgentOSSettingsWriter.saveProviderSlots(
                isolated,
                new String[]{"https://api.openai.com/v1", "", "", ""},
                new String[]{"gpt-test", "", "", ""},
                new String[]{"Основной эксперт", "Независимый эксперт", "Аудитор доказательств", "Координатор"},
                new boolean[]{false, false, false, false},
                new String[]{"", "", "", ""},
                new boolean[]{true, false, false, false});
        assertEquals("", prefs.getString("key0", ""));
        prefs.edit().clear().commit();
    }

    @Test
    public void fallbackAndMcpSecretsUseTheLegacyCompatibleEncryptedFormat() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        Context isolated = isolatedSettingsContext(app);
        SharedPreferences prefs = isolated.getSharedPreferences("agent_prefs", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();

        String apiSecret = "test-agent-api-secret-1754";
        String mcpSecret = "test-mcp-access-token-1754";
        AgentOSSettingsWriter.saveAgentSettings(
                isolated,
                "https://api.openai.com/v1",
                "gpt-test",
                apiSecret,
                false,
                "https://mcp.example.test",
                mcpSecret,
                false,
                8);

        String storedApi = prefs.getString("s_api", "");
        String storedMcp = prefs.getString("s_mcp", "");
        assertTrue(storedApi.startsWith("enc:"));
        assertTrue(storedMcp.startsWith("enc:"));
        assertNotEquals(apiSecret, storedApi);
        assertNotEquals(mcpSecret, storedMcp);
        assertEquals(apiSecret, ProviderSecretCodec.decode(storedApi).value());
        assertEquals(mcpSecret, ProviderSecretCodec.decode(storedMcp).value());
        prefs.edit().clear().commit();
    }

    private static Context isolatedSettingsContext(Context app) {
        return new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }

            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return app.getSharedPreferences("agentos_settings_writer_test_" + name, mode);
            }
        };
    }
}
