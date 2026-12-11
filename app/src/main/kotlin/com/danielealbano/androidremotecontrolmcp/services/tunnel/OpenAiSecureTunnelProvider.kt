package com.danielealbano.androidremotecontrolmcp.services.tunnel

import android.content.Context
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Runs the official OpenAI tunnel-client CLI as a child process on the Android device.
 *
 * The MCP server remains on the app's loopback listener. The runtime API key and the app's local bearer token
 * are passed only through the process environment; the generated YAML contains env: references, never secrets.
 */
class OpenAiSecureTunnelProvider
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val credentialStore: OpenAiTunnelCredentialStore,
    ) : TunnelProvider {
        private val _status = kotlinx.coroutines.flow.MutableStateFlow<TunnelStatus>(TunnelStatus.Disconnected)
        override val status = _status

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val mutex = Mutex()

        @Volatile
        private var process: Process? = null

        @Volatile
        private var monitorJob: Job? = null

        @Volatile
        private var outputReaderJob: Job? = null

        @Volatile
        private var runtimeDirectory: File? = null

        override suspend fun start(
            localPort: Int,
            config: ServerConfig,
        ) {
            mutex.withLock {
                check(process == null) { "OpenAI Secure MCP Tunnel is already running" }

                val tunnelId = config.openAiTunnelId.trim()
                if (tunnelId.isBlank()) {
                    _status.value = TunnelStatus.Error("Enter the OpenAI Secure MCP Tunnel ID in Tunnel settings")
                    return
                }

                val runtimeApiKey =
                    credentialStore.readRuntimeApiKey()
                        ?: run {
                            _status.value =
                                TunnelStatus.Error("Save an OpenAI Tunnel runtime API key in Tunnel settings")
                            return
                        }

                if (!config.bearerTokenEnabled || config.bearerToken.isBlank()) {
                    _status.value =
                        TunnelStatus.Error(
                            "Enable MCP bearer-token authentication before using the OpenAI Secure MCP Tunnel",
                        )
                    return
                }

                val executable =
                    File(context.applicationInfo.nativeLibraryDir, EXECUTABLE_NAME)
                if (!executable.isFile || !executable.canExecute()) {
                    _status.value =
                        TunnelStatus.Error(
                            "OpenAI tunnel-client is not included for this device ABI. Reinstall a compatible build.",
                        )
                    return
                }

                val directory = File(context.noBackupFilesDir, RUNTIME_DIRECTORY_NAME)
                if (!directory.exists() && !directory.mkdirs()) {
                    _status.value = TunnelStatus.Error("Could not create the OpenAI Tunnel runtime directory")
                    return
                }

                val healthUrlFile = File(directory, HEALTH_URL_FILE_NAME)
                val configFile = File(directory, CONFIG_FILE_NAME)
                healthUrlFile.delete()

                var launchedProcess: Process? = null
                try {
                    configFile.writeText(
                        buildRuntimeConfig(tunnelId, localPort, healthUrlFile.absolutePath),
                        Charsets.UTF_8,
                    )
                    configFile.setReadable(false, false)
                    configFile.setReadable(true, true)
                    configFile.setWritable(false, false)
                    configFile.setWritable(true, true)
                    configFile.setExecutable(false, false)

                    val builder =
                        ProcessBuilder(
                            executable.absolutePath,
                            "run",
                            "--config",
                            configFile.absolutePath,
                        ).directory(directory).redirectErrorStream(true)

                    builder.environment().apply {
                        put(ENV_CONTROL_PLANE_API_KEY, runtimeApiKey)
                        put(ENV_MCP_RUNTIME_AUTHORIZATION, "Bearer ${config.bearerToken}")
                    }

                    val started = builder.start()
                    launchedProcess = started
                    process = started
                    runtimeDirectory = directory
                    _status.value = TunnelStatus.Connecting
                    startOutputReader(started)
                    startMonitor(started, healthUrlFile)
                    Log.i(TAG, "OpenAI Secure MCP Tunnel runtime started")
                } catch (e: Exception) {
                    process = null
                    outputReaderJob?.cancel()
                    outputReaderJob = null
                    launchedProcess?.let { terminateProcess(it) }
                    directory.deleteRecursively()
                    runtimeDirectory = null
                    _status.value =
                        TunnelStatus.Error("Could not start OpenAI tunnel-client: ${e.message ?: "unknown error"}")
                    Log.e(TAG, "Could not start OpenAI tunnel-client", e)
                }
            }
        }

        override suspend fun stop() {
            mutex.withLock {
                val active = process
                process = null

                monitorJob?.cancel()
                monitorJob = null
                outputReaderJob?.cancel()
                outputReaderJob = null

                if (active != null) terminateProcess(active)

                runtimeDirectory?.deleteRecursively()
                runtimeDirectory = null
                _status.value = TunnelStatus.Disconnected
            }
        }

        private fun startOutputReader(active: Process) {
            outputReaderJob =
                scope.launch {
                    // Drain the child process output so its pipe cannot fill and block the runtime.
                    // Do not forward raw lines to Log: third-party diagnostics are not a secret-safe log format.
                    active.inputStream.bufferedReader().use { reader ->
                        while (reader.readLine() != null && isActive) {
                            // Intentionally discard output.
                        }
                    }
                }
        }

        private fun startMonitor(
            active: Process,
            healthUrlFile: File,
        ) {
            monitorJob =
                scope.launch {
                    try {
                        val deadline = System.nanoTime() + STARTUP_TIMEOUT_NANOS
                        var ready = false
                        while (isActive && process === active && System.nanoTime() < deadline) {
                            if (!active.isAlive) {
                                val exitCode = withContext(Dispatchers.IO) { active.waitFor() }
                                failIfCurrent(
                                    active,
                                    "OpenAI tunnel-client exited before becoming ready (code $exitCode)",
                                )
                                return@launch
                            }

                            val healthBaseUrl = healthUrlFile.takeIf { it.isFile }?.readText()?.trim()
                            if (!healthBaseUrl.isNullOrBlank() && isReady(healthBaseUrl)) {
                                ready = true
                                break
                            }
                            delay(STARTUP_POLL_INTERVAL_MS)
                        }

                        if (!ready) {
                            failIfCurrent(
                                active,
                                "OpenAI tunnel-client did not become ready before the startup timeout",
                            )
                            return@launch
                        }

                        if (process === active) {
                            _status.value =
                                TunnelStatus.Connected(
                                    endpoints = emptyList(),
                                    providerType = TunnelProviderType.OPENAI_SECURE,
                                )
                            Log.i(TAG, "OpenAI Secure MCP Tunnel is ready")
                        }

                        val exitCode = withContext(Dispatchers.IO) { active.waitFor() }
                        failIfCurrent(active, "OpenAI tunnel-client stopped (code $exitCode)")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failIfCurrent(active, "OpenAI tunnel-client runtime error: ${e.message ?: "unknown error"}")
                    }
                }
        }

        private suspend fun failIfCurrent(
            active: Process,
            message: String,
        ) {
            if (process === active) {
                process = null
                outputReaderJob?.cancel()
                outputReaderJob = null
                _status.value = TunnelStatus.Error(message)
                terminateProcess(active)
                runtimeDirectory?.deleteRecursively()
                runtimeDirectory = null
            }
        }

        private suspend fun terminateProcess(active: Process) {
            withContext(Dispatchers.IO) {
                try {
                    if (active.isAlive) {
                        active.destroy()
                        if (!active.waitFor(PROCESS_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                            active.destroyForcibly()
                            active.waitFor(PROCESS_FORCE_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        }
                    } else {
                        active.waitFor()
                    }
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    active.destroyForcibly()
                }
            }
        }

        private suspend fun isReady(baseUrl: String): Boolean =
            withContext(Dispatchers.IO) {
                val connection =
                    try {
                        URL(baseUrl.trimEnd('/') + READY_PATH).openConnection() as HttpURLConnection
                    } catch (_: Exception) {
                        return@withContext false
                    }
                try {
                    connection.connectTimeout = HEALTH_CONNECT_TIMEOUT_MS
                    connection.readTimeout = HEALTH_READ_TIMEOUT_MS
                    connection.requestMethod = "GET"
                    connection.responseCode == HttpURLConnection.HTTP_OK
                } catch (_: Exception) {
                    false
                } finally {
                    connection.disconnect()
                }
            }

        private fun buildRuntimeConfig(
            tunnelId: String,
            localPort: Int,
            healthUrlPath: String,
        ): String =
            """
            config_version: 1
            control_plane:
              tunnel_id: ${yamlQuote(tunnelId)}
              api_key: env:$ENV_CONTROL_PLANE_API_KEY
            health:
              listen_addr: "127.0.0.1:0"
              url_file: ${yamlQuote(healthUrlPath)}
            admin_ui:
              enabled: false
            log:
              level: warn
              format: json
            mcp:
              server_urls:
                - channel: main
                  url: ${yamlQuote("http://127.0.0.1:$localPort/mcp")}
              extra_headers:
                Authorization: env:$ENV_MCP_RUNTIME_AUTHORIZATION
            """.trimIndent() + "\n"

        private fun yamlQuote(value: String): String {
            val escaped =
                value
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
            return "\"$escaped\""
        }

        private companion object {
            const val TAG = "MCP:OpenAISecureTunnel"
            const val EXECUTABLE_NAME = "libtunnel_client.so"
            const val RUNTIME_DIRECTORY_NAME = "openai-secure-tunnel"
            const val CONFIG_FILE_NAME = "tunnel-client.yaml"
            const val HEALTH_URL_FILE_NAME = "health-url.txt"
            const val ENV_CONTROL_PLANE_API_KEY = "CONTROL_PLANE_API_KEY"
            const val ENV_MCP_RUNTIME_AUTHORIZATION = "MCP_RUNTIME_AUTHORIZATION"
            const val READY_PATH = "/readyz"
            const val STARTUP_TIMEOUT_NANOS = 90_000_000_000L
            const val STARTUP_POLL_INTERVAL_MS = 500L
            const val HEALTH_CONNECT_TIMEOUT_MS = 1_000
            const val HEALTH_READ_TIMEOUT_MS = 1_000
            const val PROCESS_STOP_TIMEOUT_SECONDS = 3L
            const val PROCESS_FORCE_STOP_TIMEOUT_SECONDS = 2L
        }
    }
