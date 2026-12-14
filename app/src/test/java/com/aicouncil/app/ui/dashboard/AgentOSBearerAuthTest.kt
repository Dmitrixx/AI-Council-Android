package com.aicouncil.app.ui.dashboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentOSBearerAuthTest {
    private val token = "0123456789abcdef0123456789abcdef"

    @Test
    fun acceptsMatchingBearerTokenCaseInsensitively() {
        assertTrue(AgentOSBearerAuth.isAuthorized("Bearer $token", token))
        assertTrue(AgentOSBearerAuth.isAuthorized("bearer $token", token))
    }

    @Test
    fun rejectsMissingOrMalformedAuthorization() {
        assertFalse(AgentOSBearerAuth.isAuthorized(null, token))
        assertFalse(AgentOSBearerAuth.isAuthorized("", token))
        assertFalse(AgentOSBearerAuth.isAuthorized(token, token))
        assertFalse(AgentOSBearerAuth.isAuthorized("Basic $token", token))
        assertFalse(AgentOSBearerAuth.isAuthorized("Bearer ", token))
    }

    @Test
    fun rejectsWrongTokenAndInvalidExpectedToken() {
        assertFalse(AgentOSBearerAuth.isAuthorized("Bearer wrong", token))
        assertFalse(AgentOSBearerAuth.isAuthorized("Bearer $token", "short"))
    }
}
