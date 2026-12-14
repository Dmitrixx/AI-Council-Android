package com.aicouncil.app.ui.dashboard

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

internal object AgentOSBearerAuth {
    private const val PREFIX = "Bearer "

    fun isAuthorized(header: String?, expectedToken: String): Boolean {
        if (header.isNullOrBlank() || expectedToken.length != 32) return false
        if (!header.regionMatches(0, PREFIX, 0, PREFIX.length, ignoreCase = true)) return false
        val provided = header.substring(PREFIX.length).trim()
        if (provided.isEmpty()) return false
        return MessageDigest.isEqual(
            provided.toByteArray(StandardCharsets.UTF_8),
            expectedToken.toByteArray(StandardCharsets.UTF_8)
        )
    }
}
