package com.aicouncil.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only adapter over the existing provider settings.
 *
 * This is the first step toward the AgentOS Provider Catalog. It deliberately does
 * not rewrite SharedPreferences or migrate ciphertext, so older screens remain
 * compatible until the full catalog migration is ready.
 */
public final class ProviderConfigRepository {
    public static final String SETTINGS_PREFS = "settings";
    public static final String AGENT_PREFS = "agent_prefs";
    public static final int PROVIDER_SLOT_COUNT = 4;

    public static final class ProviderConfig {
        private final int slotIndex;
        private final String endpoint;
        private final String model;
        private final String role;
        private final boolean freeProvider;
        private final String apiKey;
        private final boolean secretReadable;
        private final ProviderSecretFormat.Kind secretKind;

        ProviderConfig(int slotIndex, String endpoint, String model, String role,
                       boolean freeProvider, ProviderSecretCodec.DecodeResult secret) {
            this.slotIndex = slotIndex;
            this.endpoint = clean(endpoint);
            this.model = clean(model);
            this.role = clean(role);
            this.freeProvider = freeProvider;
            this.apiKey = secret == null ? "" : secret.value();
            this.secretReadable = secret == null || secret.isReadable();
            this.secretKind = secret == null ? ProviderSecretFormat.Kind.EMPTY : secret.kind();
        }

        public int slotIndex() { return slotIndex; }
        public String endpoint() { return endpoint; }
        public String model() { return model; }
        public String role() { return role; }
        public boolean isFreeProvider() { return freeProvider; }
        public boolean isConfigured() { return !endpoint.isEmpty() && !model.isEmpty(); }
        public boolean hasApiKey() { return !apiKey.isEmpty(); }
        public boolean isSecretReadable() { return secretReadable; }
        public ProviderSecretFormat.Kind secretKind() { return secretKind; }

        /** The decrypted key exists only in memory and is never included by toString(). */
        public String apiKeyForRequest() { return apiKey; }

        @Override public String toString() {
            return "ProviderConfig{slot=" + slotIndex + ", endpoint=" + endpoint
                    + ", model=" + model + ", role=" + role
                    + ", free=" + freeProvider + ", apiKey=<redacted>}";
        }
    }

    public static final class SearchCredentials {
        private final String braveKey;
        private final String tavilyKey;

        SearchCredentials(String braveKey, String tavilyKey) {
            this.braveKey = braveKey == null ? "" : braveKey;
            this.tavilyKey = tavilyKey == null ? "" : tavilyKey;
        }

        public String braveKeyForRequest() { return braveKey; }
        public String tavilyKeyForRequest() { return tavilyKey; }

        @Override public String toString() {
            return "SearchCredentials{braveKey=<redacted>, tavilyKey=<redacted>}";
        }
    }

    private ProviderConfigRepository() { }

    public static List<ProviderConfig> getProviders(Context context) {
        if (context == null) throw new IllegalArgumentException("context");
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE);
        List<ProviderConfig> result = new ArrayList<>(PROVIDER_SLOT_COUNT);
        for (int i = 0; i < PROVIDER_SLOT_COUNT; i++) {
            String endpoint = prefs.getString("url" + i, "");
            String model = prefs.getString("model" + i, "");
            String role = prefs.getString("expertRole" + i, ExpertRolePolicy.defaultRole(i));
            String storedKey = prefs.getString("key" + i, "");
            ProviderSecretCodec.DecodeResult secret = ProviderSecretCodec.decode(storedKey);
            result.add(new ProviderConfig(i, endpoint, model, role,
                    prefs.getBoolean("freeProvider" + i, false), secret));
        }
        return Collections.unmodifiableList(result);
    }

    /** Read a specific legacy provider slot without changing its saved values. */
    public static ProviderConfig getProvider(Context context, int slotIndex) {
        if (context == null || slotIndex < 0 || slotIndex >= PROVIDER_SLOT_COUNT) return null;
        List<ProviderConfig> providers = getProviders(context);
        return slotIndex < providers.size() ? providers.get(slotIndex) : null;
    }

    /** Slot 0 is the explicit primary slot; otherwise use the first configured slot. */
    public static ProviderConfig getPrimaryProvider(Context context) {
        List<ProviderConfig> providers = getProviders(context);
        if (!providers.isEmpty() && providers.get(0).isConfigured()) return providers.get(0);
        for (ProviderConfig provider : providers) {
            if (provider.isConfigured()) return provider;
        }
        return null;
    }

    /** Provider credentials are scoped to an endpoint; model overrides may vary within that provider. */
    public static ProviderConfig findProviderByEndpoint(Context context, String endpoint) {
        String wantedEndpoint = normalizeEndpoint(endpoint);
        if (wantedEndpoint.isEmpty()) return null;
        for (ProviderConfig provider : getProviders(context)) {
            if (provider.isConfigured() && endpointsMatch(provider.endpoint(), endpoint)) return provider;
        }
        return null;
    }

    /** Pure normalization helper used by tests and Provider Catalog selection. */
    public static boolean endpointsMatch(String first, String second) {
        String a = normalizeEndpoint(first);
        String b = normalizeEndpoint(second);
        return !a.isEmpty() && a.equals(b);
    }

    /** Only reuse credentials when both endpoint and model match the saved provider. */
    public static ProviderConfig findMatchingProvider(Context context, String endpoint, String model) {
        String wantedEndpoint = normalizeEndpoint(endpoint);
        String wantedModel = clean(model);
        if (wantedEndpoint.isEmpty() || wantedModel.isEmpty()) return null;
        for (ProviderConfig provider : getProviders(context)) {
            if (provider.isConfigured()
                    && normalizeEndpoint(provider.endpoint()).equals(wantedEndpoint)
                    && provider.model().equals(wantedModel)) {
                return provider;
            }
        }
        return null;
    }

    /**
     * Shared search keys are read first; the old AgentActivity-only encrypted values
     * are used only if the shared value is absent or unreadable.
     */
    public static SearchCredentials getSearchCredentials(Context context) {
        if (context == null) throw new IllegalArgumentException("context");
        Context app = context.getApplicationContext();
        SharedPreferences shared = app.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE);
        SharedPreferences agent = app.getSharedPreferences(AGENT_PREFS, Context.MODE_PRIVATE);
        String brave = decodeOrEmpty(shared.getString("braveSearchKey", ""));
        String tavily = decodeOrEmpty(shared.getString("tavilySearchKey", ""));
        if (brave.isEmpty()) brave = decodeOrEmpty(agent.getString("s_brave", ""));
        if (tavily.isEmpty()) tavily = decodeOrEmpty(agent.getString("s_tavily", ""));
        return new SearchCredentials(brave, tavily);
    }

    private static String decodeOrEmpty(String stored) {
        ProviderSecretCodec.DecodeResult result = ProviderSecretCodec.decode(stored);
        return result.isReadable() ? result.value() : "";
    }

    private static String normalizeEndpoint(String endpoint) {
        String value = clean(endpoint);
        if (value.isEmpty()) return "";
        try {
            java.net.URL parsed = new java.net.URL(value);
            String protocol = parsed.getProtocol().toLowerCase(java.util.Locale.ROOT);
            if ((!protocol.equals("https") && !protocol.equals("http"))
                    || parsed.getHost() == null || parsed.getHost().isEmpty()
                    || parsed.getUserInfo() != null || parsed.getQuery() != null || parsed.getRef() != null) {
                return "";
            }
            String path = parsed.getPath() == null ? "" : parsed.getPath();
            while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
            if ("/".equals(path)) path = "";
            int port = parsed.getPort();
            if (port < 0) port = "https".equals(protocol) ? 443 : 80;
            return protocol + "://" + parsed.getHost().toLowerCase(java.util.Locale.ROOT)
                    + ":" + port + path;
        } catch (Exception invalidEndpoint) {
            return "";
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
