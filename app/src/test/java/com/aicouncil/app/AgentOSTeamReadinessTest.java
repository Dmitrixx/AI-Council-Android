package com.aicouncil.app;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class AgentOSTeamReadinessTest {
    private static final String[] CLOUD_ENDPOINTS = {
            "https://api.one.example/v1",
            "https://api.two.example/v1",
            "https://api.three.example/v1",
            "https://api.four.example/v1"
    };
    private static final String[] MODELS = {"m1", "m2", "m3", "m4"};

    @Test
    public void allFourValidCloudProvidersAreReadyWithoutRestrictions() {
        AgentOSTeamReadiness.Report result = AgentOSTeamReadiness.evaluate(
                CLOUD_ENDPOINTS, MODELS, false, new boolean[4], false);
        assertTrue(result.isReady());
        assertFalse(result.isLocalOnlyEnabled());
        assertEquals(4, result.getConfiguredCount());
        assertTrue(result.getSummary().contains("4/4"));
    }

    @Test
    public void missingEndpointOrModelBlocksTeamLaunch() {
        String[] endpoints = CLOUD_ENDPOINTS.clone();
        endpoints[2] = "";
        AgentOSTeamReadiness.Report result = AgentOSTeamReadiness.evaluate(
                endpoints, MODELS, false, new boolean[4], false);
        assertFalse(result.isReady());
        assertEquals(Collections.singletonList(2), result.getMissingSlots());
    }

    @Test
    public void invalidEndpointBlocksTeamLaunch() {
        String[] endpoints = CLOUD_ENDPOINTS.clone();
        endpoints[1] = "http://public.example/v1";
        AgentOSTeamReadiness.Report result = AgentOSTeamReadiness.evaluate(
                endpoints, MODELS, false, new boolean[4], false);
        assertFalse(result.isReady());
        assertEquals(Collections.singletonList(1), result.getInvalidSlots());
    }

    @Test
    public void freeOnlyRequiresAllFourSlotsToBeMarkedFree() {
        AgentOSTeamReadiness.Report result = AgentOSTeamReadiness.evaluate(
                CLOUD_ENDPOINTS, MODELS, true,
                new boolean[]{true, true, false, true}, false);
        assertFalse(result.isReady());
        assertEquals(Collections.singletonList(2), result.getNotFreeSlots());
    }

    @Test
    public void localOnlyRejectsCloudEndpointsAndAcceptsPrivateLocalEndpoints() {
        AgentOSTeamReadiness.Report cloudResult = AgentOSTeamReadiness.evaluate(
                CLOUD_ENDPOINTS, MODELS, false, new boolean[4], true);
        assertFalse(cloudResult.isReady());
        assertTrue(cloudResult.isLocalOnlyEnabled());
        assertEquals(Arrays.asList(0, 1, 2, 3), cloudResult.getNonLocalSlots());

        String[] local = {
                "http://127.0.0.1:11434/v1",
                "http://192.168.1.20:1234/v1",
                "http://10.0.0.8:1234/v1",
                "https://local-model.local/v1"
        };
        AgentOSTeamReadiness.Report localResult = AgentOSTeamReadiness.evaluate(
                local, MODELS, false, new boolean[4], true);
        assertTrue(localResult.isReady());
        assertTrue(localResult.isLocalOnlyEnabled());
    }

    @Test
    public void localOnlyRejectsPublicPlainHttpEvenWhenAllSlotsArePresent() {
        String[] endpoints = CLOUD_ENDPOINTS.clone();
        endpoints[3] = "http://api.four.example/v1";
        AgentOSTeamReadiness.Report result = AgentOSTeamReadiness.evaluate(
                endpoints, MODELS, false, new boolean[4], true);
        assertFalse(result.isReady());
        assertEquals(Collections.singletonList(3), result.getInvalidSlots());
    }
}
