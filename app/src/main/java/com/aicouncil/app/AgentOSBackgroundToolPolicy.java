package com.aicouncil.app;

/**
 * Secure-by-default allow-list for work that may run without an interactive UI.
 *
 * Only pure calculations and bounded public read operations are allowed in the
 * first background runtime. Every other tool is denied, even when its remote
 * metadata claims that confirmation is not required.
 */
public final class AgentOSBackgroundToolPolicy {
    private AgentOSBackgroundToolPolicy() { }

    public static boolean isAllowed(String toolName, boolean requiresConfirmation) {
        if (requiresConfirmation || toolName == null) return false;
        switch (toolName) {
            case "calculate":
            case "web_search":
            case "read_url":
                return true;
            default:
                return false;
        }
    }

    public static void requireAllowed(String toolName, boolean requiresConfirmation) {
        if (!isAllowed(toolName, requiresConfirmation)) {
            throw new SecurityException("Tool is not permitted in background AgentOS execution");
        }
    }
}
