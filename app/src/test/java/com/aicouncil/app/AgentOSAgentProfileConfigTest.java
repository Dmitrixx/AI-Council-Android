package com.aicouncil.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class AgentOSAgentProfileConfigTest {
    @Test
    public void blankPromptKeepsDefaultButStillAppliesTemperature() {
        AgentLoopEngine.Config config = new AgentLoopEngine.Config();
        String defaultPrompt = config.systemPrompt;

        AgentOSAgentProfileConfig.apply(config, " \t ", 0.25d);

        assertEquals(defaultPrompt, config.systemPrompt);
        assertEquals(0.25d, config.temperature, 0d);
    }

    @Test
    public void customPromptAndTemperatureAreApplied() {
        AgentLoopEngine.Config config = new AgentLoopEngine.Config();

        AgentOSAgentProfileConfig.apply(config, "Profile prompt", 0.6d);

        assertEquals("Profile prompt", config.systemPrompt);
        assertEquals(0.6d, config.temperature, 0d);
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullConfigIsRejected() {
        AgentOSAgentProfileConfig.apply(null, "prompt", 0.5d);
    }
}
