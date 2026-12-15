package com.aicouncil.app;

/** Applies Agent profile settings to an AgentLoopEngine configuration. */
public final class AgentOSAgentProfileConfig {
    private AgentOSAgentProfileConfig() { }

    public static void apply(AgentLoopEngine.Config config,
                             String systemPrompt,
                             double temperature) {
        if (config == null) throw new IllegalArgumentException("config");
        if (systemPrompt != null && !systemPrompt.trim().isEmpty()) {
            config.systemPrompt = systemPrompt;
        }
        config.temperature = temperature;
    }
}
