package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "MCP:RootAgentSession"
private const val SU_BINARY = "su"
private const val APP_PROCESS_BINARY = "/system/bin/app_process"
private const val ROOT_AGENT_CLASS =
    "com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootControlAgentMain"

/**
 * Launches the app-bundled typed Root Agent through the user's KernelSU grant.
 *
 * The su process is used only once to start this fixed agent class with the APK as its classpath.
 * Device operations are sent over the private stdio protocol; no user-provided string is ever passed
 * to su, a shell, or a process builder.
 */
@Singleton
class RootControlAgentLauncher
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        fun launch(): RootControlAgentSession {
            val apkPath = context.applicationInfo.sourceDir
            require(apkPath.isNotBlank()) { "Application APK path is unavailable" }

            val process =
                ProcessBuilder(
                    SU_BINARY,
                    "-c",
                    "exec $APP_PROCESS_BINARY /system/bin $ROOT_AGENT_CLASS",
                ).apply {
                    environment()["CLASSPATH"] = apkPath
                    redirectErrorStream(false)
                }.start()

            return RootControlAgentSession(process)
        }
    }

/**
 * One persistent session to the dedicated privileged agent.
 *
 * The process is created by this app after KernelSU has approved its root request. The stdio pipe is
 * private to the app process, so the agent does not need to expose a TCP listener or a world-readable
 * Unix socket.
 */
class RootControlAgentSession internal constructor(
    private val process: Process,
) : Closeable {
    private val input = DataInputStream(process.inputStream)
    private val output = DataOutputStream(process.outputStream)
    private val requestMutex = Mutex()

    init {
        Thread(
            {
                runCatching {
                    process.errorStream.bufferedReader().useLines { lines ->
                        lines.forEach { line -> Log.w(TAG, line.take(MAX_LOG_LINE_CHARS)) }
                    }
                }.onFailure { Log.d(TAG, "Root agent stderr stream ended", it) }
            },
            "root-agent-stderr",
        ).apply {
            isDaemon = true
            start()
        }
    }

    internal fun isAlive(): Boolean = process.isAlive

    suspend fun request(body: ByteArray): ByteArray =
        try {
            withTimeout(requestTimeoutMs(body)) {
                withContext(Dispatchers.IO) {
                    requestMutex.withLock {
                        check(process.isAlive) { "KernelSU root agent is not running" }
                        RootControlWireProtocol.writeFrame(output, body)
                        try {
                            RootControlWireProtocol.readFrame(input)
                        } catch (e: IOException) {
                            throw IOException("KernelSU root agent connection was lost: ${e.message}", e)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            abort()
            throw e
        }

    override fun close() {
        if (process.isAlive) {
            runCatching {
                RootControlWireProtocol.writeFrame(output, RootControlWireProtocol.shutdownRequest())
            }
        }
        runCatching { output.close() }
        runCatching { process.waitFor(AGENT_STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
        if (process.isAlive) process.destroy()
        if (process.isAlive && !process.waitFor(AGENT_STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
        }
        runCatching { input.close() }
    }

    private fun abort() {
        process.destroyForcibly()
        runCatching { input.close() }
        runCatching { output.close() }
    }

    private fun requestTimeoutMs(body: ByteArray): Long {
        require(body.size >= 2) { "Root-agent request is missing its operation code" }
        return when (body[1].toInt() and 0xFF) {
            RootControlWireProtocol.Operation.HELLO.code -> {
                ROOT_AUTHORIZATION_TIMEOUT_MS
            }

            RootControlWireProtocol.Operation.CAPTURE_SCREEN.code -> {
                SCREEN_CAPTURE_TIMEOUT_MS
            }

            RootControlWireProtocol.Operation.CAPTURE_UI_HIERARCHY.code -> {
                HIERARCHY_CAPTURE_TIMEOUT_MS
            }

            RootControlWireProtocol.Operation.LONG_PRESS.code,
            RootControlWireProtocol.Operation.SWIPE.code,
            -> {
                MAX_GESTURE_TIMEOUT_MS
            }

            RootControlWireProtocol.Operation.TYPE_TEXT.code -> {
                TEXT_INPUT_TIMEOUT_MS
            }

            else -> {
                DEFAULT_ACTION_TIMEOUT_MS
            }
        }
    }

    companion object {
        private const val MAX_LOG_LINE_CHARS = 1000
        private const val AGENT_STOP_TIMEOUT_MS = 1500L
        private const val ROOT_AUTHORIZATION_TIMEOUT_MS = 65_000L
        private const val SCREEN_CAPTURE_TIMEOUT_MS = 12_000L
        private const val HIERARCHY_CAPTURE_TIMEOUT_MS = 18_000L
        private const val MAX_GESTURE_TIMEOUT_MS = 16_000L
        private const val TEXT_INPUT_TIMEOUT_MS = 30_000L
        private const val DEFAULT_ACTION_TIMEOUT_MS = 5_000L
    }
}
