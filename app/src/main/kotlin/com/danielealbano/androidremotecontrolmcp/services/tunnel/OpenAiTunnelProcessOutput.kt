package com.danielealbano.androidremotecontrolmcp.services.tunnel

import java.util.ArrayDeque

/** Keeps a small, sanitized tail of tunnel-client output for startup failure diagnostics. */
internal class OpenAiTunnelProcessOutput(
    secrets: List<String>,
) {
    private val lock = Any()
    private val recentLines = ArrayDeque<String>()
    private val sensitiveValues = secrets.filter(String::isNotEmpty)

    fun append(line: String) {
        var sanitized = line
        sensitiveValues.forEach { secret -> sanitized = sanitized.replace(secret, REDACTED) }
        sanitized = sanitized.take(MAX_INPUT_LINE_LENGTH)
        sanitized = AUTHORIZATION_REGEX.replace(sanitized) { "${it.groupValues[1]}$REDACTED" }
        sanitized = SECRET_FLAG_REGEX.replace(sanitized) { "${it.groupValues[1]}$REDACTED" }
        sanitized = SECRET_ASSIGNMENT_REGEX.replace(sanitized) { "${it.groupValues[1]}$REDACTED" }
        sanitized = BEARER_REGEX.replace(sanitized) { "${it.groupValues[1]}$REDACTED" }
        sanitized = sanitized.take(MAX_OUTPUT_LINE_LENGTH)
        if (sanitized.isBlank()) return

        synchronized(lock) {
            recentLines.addLast(sanitized)
            while (recentLines.size > MAX_OUTPUT_LINES) recentLines.removeFirst()
        }
    }

    fun failureDetails(): String? =
        synchronized(lock) {
            recentLines.takeIf { it.isNotEmpty() }?.joinToString(
                separator = "\n",
                prefix = "Tunnel-client output:\n",
            )
        }

    private companion object {
        const val MAX_INPUT_LINE_LENGTH = 1_024
        const val MAX_OUTPUT_LINE_LENGTH = 220
        const val MAX_OUTPUT_LINES = 6
        const val REDACTED = "[REDACTED]"
        val AUTHORIZATION_REGEX = Regex("""(?i)(\bauthorization\b\s*[:=]\s*bearer\s+)[^\s,"'}]+""")
        val SECRET_FLAG_REGEX =
            Regex(
                """(?i)(--(?:api-key|token|authorization|secret|password)\s+)""" +
                    """(?:"[^"]*"|'[^']*'|bearer\s+[^\s,;}]+|[^\s,;}]+)""",
            )
        val SECRET_ASSIGNMENT_REGEX =
            Regex(
                """(?i)([A-Z0-9_-]*(?:api[_-]?key|access[_-]?token|refresh[_-]?token|""" +
                    """token|authorization|secret|password)[A-Z0-9_-]*["']?\s*[:=]\s*)""" +
                    """(?:"[^"]*"|'[^']*'|bearer\s+[^\s,;}]+|[^\s,;}]+)""",
            )
        val BEARER_REGEX = Regex("""(?i)(\bbearer\s+)[A-Za-z0-9._~+/-]+=*""")
    }
}
