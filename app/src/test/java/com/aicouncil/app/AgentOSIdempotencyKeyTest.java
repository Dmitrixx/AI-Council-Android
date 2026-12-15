package com.aicouncil.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class AgentOSIdempotencyKeyTest {
    @Test
    public void sameToolStepAndArgumentsProduceSameKey() {
        String first = AgentOSIdempotencyKey.create("web_search", 2, "{\"query\":\"agentos\"}");
        String second = AgentOSIdempotencyKey.create("web_search", 2, "{\"query\":\"agentos\"}");
        assertEquals(first, second);
    }

    @Test
    public void identicalToolArgumentsInDifferentStepsDoNotConflict() {
        String first = AgentOSIdempotencyKey.create("web_search", 1, "{\"query\":\"agentos\"}");
        String second = AgentOSIdempotencyKey.create("web_search", 2, "{\"query\":\"agentos\"}");
        assertNotEquals(first, second);
    }

    @Test
    public void changedArgumentsProduceDifferentKeys() {
        String first = AgentOSIdempotencyKey.create("read_url", 1, "{\"url\":\"https://a.example\"}");
        String second = AgentOSIdempotencyKey.create("read_url", 1, "{\"url\":\"https://b.example\"}");
        assertNotEquals(first, second);
    }

    @Test(expected = IllegalArgumentException.class)
    public void blankToolNameIsRejected() {
        AgentOSIdempotencyKey.create(" ", 1, "{}");
    }
}
