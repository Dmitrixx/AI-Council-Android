package com.aicouncil.app;

/**
 * Central access gate for background AgentOS model requests.
 *
 * FreeOnly is deliberately based on the user's existing per-provider flag; it
 * cannot independently verify a provider's commercial tariff. LocalOnly restricts
 * the model endpoint to a private/local address. Search-provider billing remains
 * a separate capability and is disclosed by the UI.
 */
public final class AgentOSProviderAccessPolicy {
    public enum BlockReason {
        NONE,
        INVALID_ENDPOINT,
        LOCAL_ONLY_BLOCKS_REMOTE,
        FREE_ONLY_BLOCKS_PROVIDER
    }

    public static final class Decision {
        private final BlockReason reason;

        private Decision(BlockReason reason) {
            this.reason = reason;
        }

        public boolean isAllowed() {
            return reason == BlockReason.NONE;
        }

        public BlockReason getReason() {
            return reason;
        }

        public String getUserMessage() {
            switch (reason) {
                case INVALID_ENDPOINT:
                    return "Не настроен совместимый AI-провайдер для фонового агента.";
                case LOCAL_ONLY_BLOCKS_REMOTE:
                    return "Режим «Только локальные ИИ» запрещает запуск через выбранный удалённый провайдер.";
                case FREE_ONLY_BLOCKS_PROVIDER:
                    return "Режим «Только бесплатные» запрещает запуск: выбранный провайдер не отмечен как бесплатный.";
                default:
                    return "";
            }
        }
    }

    private AgentOSProviderAccessPolicy() { }

    public static Decision evaluate(String endpoint, boolean providerMarkedFree,
                                    boolean freeOnly, boolean localOnly) {
        if (endpoint == null || endpoint.trim().isEmpty()
                || !EndpointPolicy.isAllowedApiBase(endpoint)) {
            return new Decision(BlockReason.INVALID_ENDPOINT);
        }
        if (localOnly && !EndpointPolicy.isLocalEndpoint(endpoint)) {
            return new Decision(BlockReason.LOCAL_ONLY_BLOCKS_REMOTE);
        }
        if (freeOnly && !providerMarkedFree) {
            return new Decision(BlockReason.FREE_ONLY_BLOCKS_PROVIDER);
        }
        return new Decision(BlockReason.NONE);
    }
}
