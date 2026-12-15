package com.aicouncil.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Writes AgentOS settings using the existing preference keys and Android Keystore alias. */
public final class AgentOSSettingsWriter {
    private static final String KEY_ALIAS = "AICouncilKeyV4";
    private AgentOSSettingsWriter() { }

    public static void saveProviderSlots(Context context, String[] endpoints, String[] models,
            String[] roles, boolean[] freeProviders, String[] apiKeys, boolean[] clearKeys) throws Exception {
        if (context == null) throw new IllegalArgumentException("context");
        requireFour(endpoints, "endpoints"); requireFour(models, "models"); requireFour(roles, "roles");
        requireFour(freeProviders, "freeProviders"); requireFour(apiKeys, "apiKeys"); requireFour(clearKeys, "clearKeys");
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
        String[] safeEndpoints = new String[4], safeModels = new String[4], safeRoles = new String[4], encryptedKeys = new String[4];
        for (int i = 0; i < 4; i++) {
            safeEndpoints[i] = clean(endpoints[i]); safeModels[i] = clean(models[i]);
            safeRoles[i] = ExpertRolePolicy.sanitizeRole(roles[i]);
            validateEndpoint(safeEndpoints[i], true);
            if (apiKeys[i] != null && !apiKeys[i].trim().isEmpty()) encryptedKeys[i] = encryptSettingsFormat(apiKeys[i].trim());
        }
        SharedPreferences.Editor editor = prefs.edit();
        for (int i = 0; i < 4; i++) {
            String suffix = String.valueOf(i);
            editor.putString("url" + suffix, safeEndpoints[i]).putString("model" + suffix, safeModels[i])
                    .putString("expertRole" + suffix, safeRoles[i]).putBoolean("freeProvider" + suffix, freeProviders[i])
                    .putString("providerStatusMessage" + suffix, "Настройки изменены · перепроверьте подключение")
                    .putInt("providerStatusColor" + suffix, 0xFF8FA697)
                    .remove("providerTestFingerprint" + suffix)
                    .putString("providerModelsStatusMessage" + suffix, "Список моделей не проверен")
                    .putString("providerModelsConfigFingerprint" + suffix, "");
            if (clearKeys[i]) editor.putString("key" + suffix, "");
            else if (encryptedKeys[i] != null) editor.putString("key" + suffix, encryptedKeys[i]);
        }
        if (!editor.commit()) throw new IllegalStateException("Не удалось записать настройки провайдеров");
    }

    public static void saveAgentSettings(Context context, String endpoint, String model, String apiKey,
            boolean clearApiKey, String mcpUrl, String mcpToken, boolean clearMcpToken, int maxSteps) throws Exception {
        if (context == null) throw new IllegalArgumentException("context");
        String safeEndpoint = clean(endpoint), safeMcpUrl = clean(mcpUrl);
        validateEndpoint(safeEndpoint, true); validateEndpoint(safeMcpUrl, true);
        String encryptedApi = apiKey == null || apiKey.trim().isEmpty() ? null : encryptPackedFormat(apiKey.trim());
        String encryptedMcp = mcpToken == null || mcpToken.trim().isEmpty() ? null : encryptPackedFormat(mcpToken.trim());
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences("agent_prefs", Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit().putString("endpoint", safeEndpoint).putString("model", clean(model))
                .putString("mcp_url", safeMcpUrl).putString("max_steps", String.valueOf(Math.max(1, Math.min(20, maxSteps))));
        if (clearApiKey) editor.putString("s_api", ""); else if (encryptedApi != null) editor.putString("s_api", encryptedApi);
        if (clearMcpToken) editor.putString("s_mcp", ""); else if (encryptedMcp != null) editor.putString("s_mcp", encryptedMcp);
        if (!editor.commit()) throw new IllegalStateException("Не удалось записать настройки агента");
    }

    public static boolean isValidHttpEndpoint(String value) {
        if (value == null || value.trim().isEmpty()) return true;
        try { validateEndpoint(value, false); return true; } catch (Exception invalid) { return false; }
    }

    private static void validateEndpoint(String value, boolean allowEmpty) throws Exception {
        if (value == null || value.trim().isEmpty()) { if (allowEmpty) return; throw new IllegalArgumentException("Endpoint не может быть пустым"); }
        URL url = new URL(value.trim());
        String protocol = url.getProtocol();
        if ((! "http".equalsIgnoreCase(protocol) && ! "https".equalsIgnoreCase(protocol))
                || url.getHost() == null || url.getHost().trim().isEmpty()
                || url.getUserInfo() != null || url.getQuery() != null || url.getRef() != null) {
            throw new IllegalArgumentException("Endpoint должен быть корректным HTTP(S) URL без логина, query и fragment");
        }
    }

    private static String encryptSettingsFormat(String plain) throws Exception {
        byte[][] value = encrypt(plain);
        return "enc:" + Base64.encodeToString(value[0], Base64.NO_WRAP) + ":" + Base64.encodeToString(value[1], Base64.NO_WRAP);
    }
    private static String encryptPackedFormat(String plain) throws Exception {
        byte[][] value = encrypt(plain); byte[] packed = new byte[value[0].length + value[1].length];
        System.arraycopy(value[0], 0, packed, 0, value[0].length);
        System.arraycopy(value[1], 0, packed, value[0].length, value[1].length);
        return "enc:" + Base64.encodeToString(packed, Base64.NO_WRAP);
    }
    private static byte[][] encrypt(String plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        return new byte[][]{cipher.getIV(), cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8))};
    }
    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (store.containsAlias(KEY_ALIAS)) {
            KeyStore.Entry entry = store.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            throw new IllegalStateException("Существующий Keystore alias не является SecretKey");
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
    private static void requireFour(Object[] values, String name) {
        if (values == null || values.length != 4) throw new IllegalArgumentException(name + " must contain four slots");
    }
    private static void requireFour(boolean[] values, String name) {
        if (values == null || values.length != 4) throw new IllegalArgumentException(name + " must contain four slots");
    }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
