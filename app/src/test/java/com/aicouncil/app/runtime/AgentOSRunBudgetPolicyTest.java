package com.aicouncil.app.runtime;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class AgentOSRunBudgetPolicyTest {
    @Test public void zeroOrNegativeBudgetUsesSafeDefault() {
        assertEquals(16_384L, AgentOSRunBudgetPolicy.normalizeTotal(0L));
        assertEquals(16_384L, AgentOSRunBudgetPolicy.normalizeTotal(-1L));
    }
    @Test public void configuredBudgetIsCapped() {
        assertEquals(65_536L, AgentOSRunBudgetPolicy.normalizeTotal(100_000L));
        assertEquals(4_096L, AgentOSRunBudgetPolicy.normalizeTotal(4_096L));
    }
    @Test public void reserveNeverExceedsRequestedOrRemainingBudget() {
        assertEquals(1_024, AgentOSRunBudgetPolicy.reserve(4_096L, 0L, 1_024));
        assertEquals(512, AgentOSRunBudgetPolicy.reserve(4_096L, 3_584L, 1_024));
        assertEquals(0, AgentOSRunBudgetPolicy.reserve(4_096L, 4_096L, 1_024));
    }
    @Test public void knownUsageReplacesReservationAndRefundsUnusedTokens() {
        assertEquals(400L, AgentOSRunBudgetPolicy.settleSpent(1_024L, 1_024, 400, true, true));
    }
    @Test public void unknownUsageConservativelyKeepsReservationWhenRequestMayHaveRun() {
        assertEquals(1_024L, AgentOSRunBudgetPolicy.settleSpent(1_024L, 1_024, 0, false, true));
    }
    @Test public void definitelyUnsentRequestRefundsReservation() {
        assertEquals(0L, AgentOSRunBudgetPolicy.settleSpent(1_024L, 1_024, 0, false, false));
    }
    @Test public void providerOverrunIsNotHiddenAndExhaustsRemainingBudget() {
        long spent = AgentOSRunBudgetPolicy.settleSpent(1_024L, 1_024, 1_500, true, true);
        assertEquals(1_500L, spent);
        assertEquals(0L, AgentOSRunBudgetPolicy.remaining(1_024L, spent));
    }
}
