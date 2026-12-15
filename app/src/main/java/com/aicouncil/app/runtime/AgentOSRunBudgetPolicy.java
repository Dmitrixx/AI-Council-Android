package com.aicouncil.app.runtime;

/**
 * Durable output-token budget rules for one AgentOS run.
 * This is a completion-token cap, not a currency-cost estimate. Input tokens and
 * external search-provider charges are outside this budget.
 */
public final class AgentOSRunBudgetPolicy {
    public static final long DEFAULT_TOTAL_OUTPUT_TOKENS = 16_384L;
    public static final long MAX_TOTAL_OUTPUT_TOKENS = 65_536L;
    public static final int DEFAULT_REQUEST_OUTPUT_TOKENS = 1_024;
    public static final int MAX_REQUEST_OUTPUT_TOKENS = 8_192;

    private AgentOSRunBudgetPolicy() { }

    public static long normalizeTotal(long requested) {
        if (requested <= 0L) return DEFAULT_TOTAL_OUTPUT_TOKENS;
        return Math.min(MAX_TOTAL_OUTPUT_TOKENS, requested);
    }

    public static long remaining(long total, long spent) {
        return Math.max(0L, normalizeTotal(total) - Math.max(0L, spent));
    }

    public static int reserve(long total, long spent, int requested) {
        if (requested <= 0) return 0;
        return (int) Math.min(remaining(total, spent),
                Math.min(requested, MAX_REQUEST_OUTPUT_TOKENS));
    }

    /** Replace a reservation with usage, or keep it when a request may have been billed. */
    public static long settleSpent(long spent, int reserved, int actual,
                                   boolean usageReported, boolean requestMayHaveBeenProcessed) {
        long base = Math.max(0L, Math.max(0L, spent) - Math.max(0, reserved));
        long consumed = !requestMayHaveBeenProcessed ? 0L
                : usageReported ? Math.max(0, actual) : Math.max(0, reserved);
        if (Long.MAX_VALUE - base < consumed) return Long.MAX_VALUE;
        return base + consumed;
    }
}
