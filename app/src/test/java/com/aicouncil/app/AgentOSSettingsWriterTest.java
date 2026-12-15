package com.aicouncil.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class AgentOSSettingsWriterTest {
    @Test public void acceptsHttpAndHttpsEndpoints() {
        assertTrue(AgentOSSettingsWriter.isValidHttpEndpoint("https://api.openai.com/v1"));
        assertTrue(AgentOSSettingsWriter.isValidHttpEndpoint("http://192.168.1.10:11434/v1"));
    }
    @Test public void rejectsUnsupportedOrMalformedEndpoints() {
        assertFalse(AgentOSSettingsWriter.isValidHttpEndpoint("ftp://api.example.com"));
        assertFalse(AgentOSSettingsWriter.isValidHttpEndpoint("https:///v1"));
        assertFalse(AgentOSSettingsWriter.isValidHttpEndpoint("https://user:pass@example.com/v1"));
        assertFalse(AgentOSSettingsWriter.isValidHttpEndpoint("https://example.com/v1?token=secret"));
    }
    @Test public void emptyOptionalEndpointIsAllowed() {
        assertTrue(AgentOSSettingsWriter.isValidHttpEndpoint(""));
        assertTrue(AgentOSSettingsWriter.isValidHttpEndpoint(null));
    }
}
