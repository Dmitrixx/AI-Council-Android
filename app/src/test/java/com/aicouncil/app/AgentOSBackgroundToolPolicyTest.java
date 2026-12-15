package com.aicouncil.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class AgentOSBackgroundToolPolicyTest {
    @Test
    public void permitsOnlyReadOnlyAllowListedTools() {
        assertTrue(AgentOSBackgroundToolPolicy.isAllowed("calculate", false));
        assertTrue(AgentOSBackgroundToolPolicy.isAllowed("web_search", false));
        assertTrue(AgentOSBackgroundToolPolicy.isAllowed("read_url", false));
    }

    @Test
    public void rejectsMcpWebhookWriteAndUnknownTools() {
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed("mcp_server_delete", false));
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed("webhook_send", false));
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed("write_file", false));
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed("unknown", false));
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed(null, false));
    }

    @Test
    public void rejectsEveryToolThatRequiresInteractiveApproval() {
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed("calculate", true));
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed("web_search", true));
        assertFalse(AgentOSBackgroundToolPolicy.isAllowed("read_url", true));
        assertThrows(SecurityException.class,
                () -> AgentOSBackgroundToolPolicy.requireAllowed("webhook_send", false));
    }
}
