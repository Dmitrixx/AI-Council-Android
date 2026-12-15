package com.aicouncil.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AgentOSProviderAccessPolicyTest {
    @Test
    public void cloudProviderAllowedWhenRestrictionsAreDisabled() {
        assertTrue(AgentOSProviderAccessPolicy.evaluate(
                "https://api.example.com/v1", false, false, false).isAllowed());
    }

    @Test
    public void localOnlyRejectsRemoteProviderEvenWhenMarkedFree() {
        AgentOSProviderAccessPolicy.Decision decision = AgentOSProviderAccessPolicy.evaluate(
                "https://api.example.com/v1", true, false, true);

        assertFalse(decision.isAllowed());
        assertEquals(AgentOSProviderAccessPolicy.BlockReason.LOCAL_ONLY_BLOCKS_REMOTE,
                decision.getReason());
    }

    @Test
    public void localOnlyAllowsPrivateLanAndLoopbackEndpoints() {
        assertTrue(AgentOSProviderAccessPolicy.evaluate(
                "http://192.168.1.20:11434/v1", false, false, true).isAllowed());
        assertTrue(AgentOSProviderAccessPolicy.evaluate(
                "http://127.0.0.1:11434/v1", false, false, true).isAllowed());
    }

    @Test
    public void freeOnlyRejectsProviderNotMarkedFree() {
        AgentOSProviderAccessPolicy.Decision decision = AgentOSProviderAccessPolicy.evaluate(
                "https://api.example.com/v1", false, true, false);

        assertFalse(decision.isAllowed());
        assertEquals(AgentOSProviderAccessPolicy.BlockReason.FREE_ONLY_BLOCKS_PROVIDER,
                decision.getReason());
    }

    @Test
    public void freeOnlyAllowsUserMarkedFreeProvider() {
        assertTrue(AgentOSProviderAccessPolicy.evaluate(
                "https://api.example.com/v1", true, true, false).isAllowed());
    }

    @Test
    public void localAndFreeRestrictionsMustBothPass() {
        assertTrue(AgentOSProviderAccessPolicy.evaluate(
                "http://10.0.0.5:11434/v1", true, true, true).isAllowed());
        assertFalse(AgentOSProviderAccessPolicy.evaluate(
                "http://10.0.0.5:11434/v1", false, true, true).isAllowed());
    }

    @Test
    public void malformedAndEmptyEndpointsAreRejected() {
        assertEquals(AgentOSProviderAccessPolicy.BlockReason.INVALID_ENDPOINT,
                AgentOSProviderAccessPolicy.evaluate("", true, false, false).getReason());
        assertEquals(AgentOSProviderAccessPolicy.BlockReason.INVALID_ENDPOINT,
                AgentOSProviderAccessPolicy.evaluate("http://8.8.8.8/v1", true, false, false)
                        .getReason());
    }
}
