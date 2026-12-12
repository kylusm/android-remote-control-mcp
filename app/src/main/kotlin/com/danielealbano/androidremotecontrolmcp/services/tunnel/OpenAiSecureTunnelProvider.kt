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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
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
@Suppress("TooManyFunctions")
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
                when (val preparation = prepareRuntime(localPort, config)) {
                    is StartPreparation.Invalid -> _status.value = TunnelStatus.Error(preparation.message)
                    is StartPreparation.Ready -> launchRuntime(preparation.runtime)
                }
            }
        }

        private fun prepareRuntime(
            localPort: Int,
            config: ServerConfig,
        ): StartPreparation {
            val tunnelId = config.openAiTunnelId.trim()
            val runtimeApiKey = credentialStore.readRuntimeApiKey()
            val bearerToken = config.bearerToken.takeIf { config.bearerTokenEnabled && it.isNotBlank() }
            val executable = File(context.applicationInfo.nativeLibraryDir, EXECUTABLE_NAME)
            val directory = File(context.noBackupFilesDir, RUNTIME_DIRECTORY_NAME)
            val validationError =
                when {
                    tunnelId.isBlank() -> {
                        "Enter the OpenAI Secure MCP Tunnel ID in Tunnel settings"
                    }

                    runtimeApiKey.isNullOrBlank() -> {
                        "Save an OpenAI Tunnel runtime API key in Tunnel settings"
                    }

                    bearerToken == null && !config.oauthEnabled -> {
                        "Enable MCP bearer-token or OAuth authentication before using this tunnel"
                    }

                    !executable.isFile || !executable.canExecute() -> {
                        "OpenAI tunnel-client is not included for this device ABI. Reinstall a compatible build."
                    }

                    else -> {
                        null
                    }
                }

            return when {
                validationError != null -> {
                    StartPreparation.Invalid(validationError)
                }

                !directory.exists() && !directory.mkdirs() -> {
                    StartPreparation.Invalid("Could not create the OpenAI Tunnel runtime directory")
                }

                else -> {
                    StartPreparation.Ready(
                        RuntimeLaunch(
                            tunnelId = tunnelId,
                            runtimeApiKey = requireNotNull(runtimeApiKey),
                            bearerToken = bearerToken,
                            localPort = localPort,
                            executable = executable,
                            directory = directory,
                            configFile = File(directory, CONFIG_FILE_NAME),
                            healthUrlFile = File(directory, HEALTH_URL_FILE_NAME),
                        ),
                    )
                }
            }
        }

        private suspend fun launchRuntime(runtime: RuntimeLaunch) {
            runtime.healthUrlFile.delete()
            var launchedProcess: Process? = null
            try {
                writeRuntimeConfig(runtime)
                val builder =
                    ProcessBuilder(
                        runtime.executable.absolutePath,
                        "run",
                        "--config",
                        runtime.configFile.absolutePath,
                    ).directory(runtime.directory).redirectErrorStream(true)
                builder.environment().apply {
                    put(ENV_CONTROL_PLANE_API_KEY, runtime.runtimeApiKey)
                    runtime.bearerToken?.let {
                        put(ENV_MCP_RUNTIME_AUTHORIZATION, "Bearer $it")
                    }
                }

                val started = builder.start()
                launchedProcess = started
                process = started
                runtimeDirectory = runtime.directory
                _status.value = TunnelStatus.Connecting
                val output = startOutputReader(started, runtime)
                startMonitor(started, runtime.healthUrlFile, output)
                Log.i(TAG, "OpenAI Secure MCP Tunnel runtime started")
            } catch (e: IOException) {
                handleStartupFailure(runtime, launchedProcess, e)
            } catch (e: SecurityException) {
                handleStartupFailure(runtime, launchedProcess, e)
            } catch (e: IllegalArgumentException) {
                handleStartupFailure(runtime, launchedProcess, e)
            } catch (e: IllegalStateException) {
                handleStartupFailure(runtime, launchedProcess, e)
            }
        }

        private fun writeRuntimeConfig(runtime: RuntimeLaunch) {
            runtime.configFile.writeText(
                buildRuntimeConfig(
                    runtime.tunnelId,
                    runtime.localPort,
                    runtime.healthUrlFile.absolutePath,
                    runtime.bearerToken != null,
                ),
                Charsets.UTF_8,
            )
            runtime.configFile.setReadable(false, false)
            runtime.configFile.setReadable(true, true)
            runtime.configFile.setWritable(false, false)
            runtime.configFile.setWritable(true, true)
            runtime.configFile.setExecutable(false, false)
        }

        private suspend fun handleStartupFailure(
            runtime: RuntimeLaunch,
            launchedProcess: Process?,
            error: Throwable,
        ) {
            process = null
            outputReaderJob?.cancel()
            outputReaderJob = null
            if (launchedProcess != null) terminateProcess(launchedProcess)
            runtime.directory.deleteRecursively()
            runtimeDirectory = null
            _status.value =
                TunnelStatus.Error("Could not start OpenAI tunnel-client: ${error.message ?: "unknown error"}")
            Log.e(TAG, "Could not start OpenAI tunnel-client", error)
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

        private fun startOutputReader(
            active: Process,
            runtime: RuntimeLaunch,
        ): OpenAiTunnelProcessOutput {
            val output =
                OpenAiTunnelProcessOutput(
                    listOf(runtime.tunnelId, runtime.runtimeApiKey, runtime.bearerToken).filterNotNull(),
                )
            outputReaderJob =
                scope.launch {
                    try {
                        active.inputStream.bufferedReader().use { reader ->
                            while (isActive) {
                                val line = reader.readLine() ?: break
                                output.append(line)
                            }
                        }
                    } catch (_: IOException) {
                        // A closed process stream is expected during shutdown.
                    }
                }
            return output
        }

        private fun startMonitor(
            active: Process,
            healthUrlFile: File,
            output: OpenAiTunnelProcessOutput,
        ) {
            monitorJob = scope.launch { monitorRuntime(active, healthUrlFile, output) }
        }

        private suspend fun monitorRuntime(
            active: Process,
            healthUrlFile: File,
            output: OpenAiTunnelProcessOutput,
        ) {
            try {
                if (!waitUntilReady(active, healthUrlFile, output)) {
                    val details = output.failureDetails()?.let { "\n$it" }.orEmpty()
                    failIfCurrent(
                        active,
                        "OpenAI tunnel-client did not become ready before the startup timeout$details",
                    )
                    return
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
                awaitOutputDrain()
                failIfCurrent(active, processExitMessage("OpenAI tunnel-client stopped", exitCode, output))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                failIfCurrent(active, "OpenAI tunnel-client runtime I/O error: ${e.message ?: "unknown error"}")
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                failIfCurrent(active, "OpenAI tunnel-client monitor was interrupted")
            } catch (e: IllegalArgumentException) {
                failIfCurrent(active, "OpenAI tunnel-client runtime configuration error", e)
            } catch (e: SecurityException) {
                failIfCurrent(active, "OpenAI tunnel-client runtime permission error", e)
            }
        }

        private suspend fun waitUntilReady(
            active: Process,
            healthUrlFile: File,
            output: OpenAiTunnelProcessOutput,
        ): Boolean {
            val deadline = System.nanoTime() + STARTUP_TIMEOUT_NANOS
            var ready = false
            var monitoring = true
            while (!ready && System.nanoTime() < deadline && monitoring) {
                monitoring = currentCoroutineContext().isActive && process === active
                if (monitoring && !active.isAlive) {
                    val exitCode = withContext(Dispatchers.IO) { active.waitFor() }
                    awaitOutputDrain()
                    failIfCurrent(
                        active,
                        processExitMessage("OpenAI tunnel-client exited before becoming ready", exitCode, output),
                    )
                    monitoring = false
                }

                if (monitoring) {
                    val healthBaseUrl = healthUrlFile.takeIf { it.isFile }?.readText()?.trim()
                    ready = !healthBaseUrl.isNullOrBlank() && isReady(healthBaseUrl)
                    if (!ready) delay(STARTUP_POLL_INTERVAL_MS)
                }
            }
            return ready && process === active
        }

        private suspend fun awaitOutputDrain() {
            withTimeoutOrNull(OUTPUT_DRAIN_TIMEOUT_MS) { outputReaderJob?.join() }
        }

        private fun processExitMessage(
            description: String,
            exitCode: Int,
            output: OpenAiTunnelProcessOutput,
        ): String {
            val details = output.failureDetails()?.let { "\n$it" }.orEmpty()
            return "$description (code $exitCode)$details"
        }

        private suspend fun failIfCurrent(
            active: Process,
            message: String,
            cause: Throwable? = null,
        ) {
            mutex.withLock {
                if (process === active) {
                    cause?.let { Log.w(TAG, "OpenAI tunnel-client monitor failed", it) }
                    process = null
                    outputReaderJob?.cancel()
                    outputReaderJob = null
                    _status.value = TunnelStatus.Error(message)
                    terminateProcess(active)
                    runtimeDirectory?.deleteRecursively()
                    runtimeDirectory = null
                }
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
                    } catch (_: IOException) {
                        return@withContext false
                    } catch (_: IllegalArgumentException) {
                        return@withContext false
                    } catch (_: SecurityException) {
                        return@withContext false
                    }
                try {
                    connection.connectTimeout = HEALTH_CONNECT_TIMEOUT_MS
                    connection.readTimeout = HEALTH_READ_TIMEOUT_MS
                    connection.requestMethod = "GET"
                    connection.responseCode == HttpURLConnection.HTTP_OK
                } catch (_: IOException) {
                    false
                } finally {
                    connection.disconnect()
                }
            }

        private fun buildRuntimeConfig(
            tunnelId: String,
            localPort: Int,
            healthUrlPath: String,
            includeBearerHeader: Boolean,
        ): String {
            val baseConfig =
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
                """.trimIndent()
            val bearerHeader =
                if (includeBearerHeader) {
                    "  extra_headers:\n    Authorization: env:$ENV_MCP_RUNTIME_AUTHORIZATION"
                } else {
                    ""
                }
            return "$baseConfig\n$bearerHeader\n"
        }

        private fun yamlQuote(value: String): String {
            val escaped =
                value
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
            return "\"$escaped\""
        }

        private sealed interface StartPreparation {
            data class Invalid(
                val message: String,
            ) : StartPreparation

            data class Ready(
                val runtime: RuntimeLaunch,
            ) : StartPreparation
        }

        private data class RuntimeLaunch(
            val tunnelId: String,
            val runtimeApiKey: String,
            val bearerToken: String?,
            val localPort: Int,
            val executable: File,
            val directory: File,
            val configFile: File,
            val healthUrlFile: File,
        )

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
            const val OUTPUT_DRAIN_TIMEOUT_MS = 300L
        }
    }
