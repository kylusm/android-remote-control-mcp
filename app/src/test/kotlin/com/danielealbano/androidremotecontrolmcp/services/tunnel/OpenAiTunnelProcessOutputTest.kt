package com.danielealbano.androidremotecontrolmcp.services.tunnel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("OpenAiTunnelProcessOutput")
class OpenAiTunnelProcessOutputTest {
    @Test
    fun `failure details are absent when the process emitted no output`() {
        val output = OpenAiTunnelProcessOutput(emptyList())

        assertNull(output.failureDetails())
    }

    @Test
    fun `failure details redact runtime credentials and credential-shaped output`() {
        val output =
            OpenAiTunnelProcessOutput(
                listOf("tunnel-id-secret", "runtime-api-key-secret", "local-bearer-secret"),
            )
        output.append("failed tunnel=tunnel-id-secret api_key=runtime-api-key-secret")
        output.append("Authorization: Bearer local-bearer-secret")
        output.append("CONTROL_PLANE_API_KEY=unexpected-api-key-secret")
        output.append("access_token=unexpected-access-token-secret")
        output.append("--token unexpected-cli-token-secret")

        val details = requireNotNull(output.failureDetails())

        assertTrue(details.contains("tunnel=[REDACTED]"), details)
        assertTrue(details.contains("Authorization: [REDACTED]"), details)
        assertTrue(details.contains("CONTROL_PLANE_API_KEY=[REDACTED]"), details)
        assertTrue(details.contains("access_token=[REDACTED]"), details)
        assertTrue(details.contains("--token [REDACTED]"), details)
        assertFalse(details.contains("tunnel-id-secret"), details)
        assertFalse(details.contains("runtime-api-key-secret"), details)
        assertFalse(details.contains("local-bearer-secret"), details)
        assertFalse(details.contains("unexpected-api-key-secret"), details)
        assertFalse(details.contains("unexpected-access-token-secret"), details)
        assertFalse(details.contains("unexpected-cli-token-secret"), details)
    }

    @Test
    fun `known credentials are redacted before input truncation`() {
        val secret = "credential-".repeat(200)
        val output = OpenAiTunnelProcessOutput(listOf(secret))
        output.append("value=$secret")

        val details = requireNotNull(output.failureDetails())

        assertTrue(details.contains("value=[REDACTED]"), details)
        assertFalse(details.contains(secret.take(220)), details)
    }

    @Test
    fun `failure details keep only the newest bounded lines`() {
        val output = OpenAiTunnelProcessOutput(emptyList())
        repeat(10) { output.append("line-$it") }

        val details = requireNotNull(output.failureDetails())

        assertFalse(details.contains("line-0"), details)
        assertFalse(details.contains("line-3"), details)
        assertTrue(details.contains("line-4"), details)
        assertTrue(details.contains("line-9"), details)
        assertEquals(6, details.lines().count { it.startsWith("line-") })
    }

    @Test
    fun `failure details truncate oversized individual lines`() {
        val output = OpenAiTunnelProcessOutput(emptyList())
        output.append("x".repeat(500))

        val details = requireNotNull(output.failureDetails())
        val line = details.substringAfter('\n')

        assertEquals(220, line.length)
    }
}
