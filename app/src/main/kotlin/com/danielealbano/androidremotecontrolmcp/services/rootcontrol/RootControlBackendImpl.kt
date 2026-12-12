package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

import android.graphics.BitmapFactory
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val ROOT_AGENT_CAP_SCREEN_CAPTURE = 1
private const val ROOT_AGENT_CAP_INPUT_INJECTION = 1 shl 1
private const val ROOT_AGENT_CAP_UI_HIERARCHY = 1 shl 2
private const val ROOT_AGENT_MAX_FRAME_BYTES = 32 * 1024 * 1024
private const val ROOT_AGENT_MAX_XML_BYTES = 16 * 1024 * 1024
private const val MAX_BATCH_STEPS = 64
private const val MAX_BATCH_DURATION_MS = 75_000L
private const val STABILITY_POLL_INTERVAL_MS = 120L
private const val STABLE_FRAME_MATCHES_REQUIRED = 2
private const val STABLE_SIMILARITY_PERCENT = 99.0
private const val PIXEL_LUMINANCE_TOLERANCE = 18
private const val FINGERPRINT_COLUMNS = 32
private const val FINGERPRINT_ROWS = 32

/**
 * KernelSU-backed visual control implementation.
 *
 * The app-side backend keeps one private stdio session to RootControlAgentMain. It maps the agent's
 * capabilities to the existing MCP control flow and performs visual settle checks between steps.
 */
@Singleton
class RootControlBackendImpl
    @Inject
    constructor(
        private val launcher: RootControlAgentLauncher,
    ) : RootControlBackend {
        private val lifecycleMutex = Mutex()

        @Volatile
        private var session: RootControlAgentSession? = null

        @Volatile
        private var currentStatus: RootControlStatus = RootControlStatus.NotConnected

        override suspend fun connect(): RootControlStatus =
            lifecycleMutex.withLock {
                session?.takeIf(RootControlAgentSession::isAlive)?.let { return@withLock currentStatus }
                disconnectLocked()

                val candidate =
                    try {
                        withContext(Dispatchers.IO) { launcher.launch() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        currentStatus = RootControlStatus.RootPermissionNotGranted
                        return@withLock currentStatus
                    }

                try {
                    val response = candidate.request(RootControlWireProtocol.helloRequest())
                    val payload =
                        RootControlWireProtocol.decodeResponse(
                            response,
                            RootControlWireProtocol.Operation.HELLO,
                        )
                    val agentVersion = RootControlWireProtocol.readUtf8(payload, 128)
                    val rootUid = payload.readInt()
                    val flags = payload.readInt()
                    RootControlWireProtocol.requireNoTrailingBytes(payload)

                    if (rootUid != ROOT_UID && rootUid != ANDROID_SHELL_UID) {
                        throw RootControlAgentException(
                            "The privileged agent started with an unsupported uid=$rootUid (expected root 0 or shell 2000)",
                        )
                    }

                    val capabilities =
                        buildSet {
                            if (flags and ROOT_AGENT_CAP_SCREEN_CAPTURE != 0) add(RootControlCapability.SCREEN_CAPTURE)
                            if (flags and ROOT_AGENT_CAP_INPUT_INJECTION != 0) add(RootControlCapability.INPUT_INJECTION)
                            if (flags and ROOT_AGENT_CAP_UI_HIERARCHY != 0) add(RootControlCapability.UI_HIERARCHY)
                            if (ROOT_CONTROL_BATCH_ENABLED) add(RootControlCapability.BATCH_OPERATIONS)
                            if (ROOT_CONTROL_STABILITY_ENABLED) add(RootControlCapability.UI_STABILITY_DETECTION)
                        }

                    if (RootControlCapability.SCREEN_CAPTURE !in capabilities ||
                        RootControlCapability.INPUT_INJECTION !in capabilities
                    ) {
                        throw RootControlAgentException("The root agent lacks screenshot or input-injection support")
                    }

                    session = candidate
                    currentStatus =
                        RootControlStatus.Ready(
                            agentVersion = agentVersion,
                            rootUid = rootUid,
                            capabilities = capabilities,
                        )
                    currentStatus
                } catch (e: CancellationException) {
                    withContext(Dispatchers.IO) { candidate.close() }
                    currentStatus = RootControlStatus.NotConnected
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.IO) { candidate.close() }
                    currentStatus =
                        if (e is RootControlAgentException && e.message?.contains("unsupported uid=") == true) {
                            RootControlStatus.RootPermissionNotGranted
                        } else {
                            RootControlStatus.Unavailable(e.message ?: "Could not start the root control agent")
                        }
                    currentStatus
                }
            }

        override suspend fun disconnect() {
            lifecycleMutex.withLock { disconnectLocked() }
        }

        override suspend fun status(): RootControlStatus {
            val current = currentStatus
            if (session?.isAlive() == false) {
                disconnect()
                return RootControlStatus.Unavailable("KernelSU root agent is no longer running")
            }
            return current
        }

        override suspend fun captureScreen(): RootScreenFrame {
            val connected = requireSession()
            val response = connected.request(RootControlWireProtocol.captureScreenRequest())
            val payload =
                RootControlWireProtocol.decodeResponse(
                    response,
                    RootControlWireProtocol.Operation.CAPTURE_SCREEN,
                )
            val mimeType = RootControlWireProtocol.readUtf8(payload, 32)
            val width = payload.readInt()
            val height = payload.readInt()
            val rotation = payload.readInt()
            val capturedAt = payload.readLong()
            val imageSize = payload.readInt()
            require(imageSize in 1..(ROOT_AGENT_MAX_FRAME_BYTES - 64)) { "Screenshot payload size is invalid" }
            val image = ByteArray(imageSize)
            payload.readFully(image)
            RootControlWireProtocol.requireNoTrailingBytes(payload)
            return RootScreenFrame(image, mimeType, width, height, rotation, capturedAt)
        }

        override suspend fun captureUiHierarchy(): RootUiHierarchy? {
            val ready = status() as? RootControlStatus.Ready ?: return null
            if (RootControlCapability.UI_HIERARCHY !in ready.capabilities) return null

            val connected = requireSession()
            val response = connected.request(RootControlWireProtocol.captureUiHierarchyRequest())
            val payload =
                RootControlWireProtocol.decodeResponse(
                    response,
                    RootControlWireProtocol.Operation.CAPTURE_UI_HIERARCHY,
                )
            val capturedAt = payload.readLong()
            val xmlSize = payload.readInt()
            require(xmlSize in 1..ROOT_AGENT_MAX_XML_BYTES) { "UI hierarchy payload size is invalid" }
            val xmlBytes = ByteArray(xmlSize)
            payload.readFully(xmlBytes)
            RootControlWireProtocol.requireNoTrailingBytes(payload)
            return RootUiHierarchy(String(xmlBytes, Charsets.UTF_8), capturedAt)
        }

        override suspend fun perform(action: RootInputAction): RootControlStepResult =
            performBatch(
                steps = listOf(RootControlStep(action = action, waitForUiStable = false)),
            ).steps.single()

        override suspend fun performBatch(
            steps: List<RootControlStep>,
            stopOnFailure: Boolean,
        ): RootControlBatchResult {
            require(steps.size <= MAX_BATCH_STEPS) { "A root control batch may contain at most $MAX_BATCH_STEPS steps" }
            if (steps.isEmpty()) return RootControlBatchResult(emptyList(), stoppedAfterFailure = false)

            requireSession()
            val results = ArrayList<RootControlStepResult>(steps.size)
            var stoppedAfterFailure = false
            val batchStartedAt = SystemClock.elapsedRealtime()

            for ((index, step) in steps.withIndex()) {
                val elapsedBatchMs = SystemClock.elapsedRealtime() - batchStartedAt
                if (elapsedBatchMs >= MAX_BATCH_DURATION_MS) {
                    results +=
                        RootControlStepResult(
                            index = index,
                            succeeded = false,
                            durationMs = 0L,
                            screenChanged = null,
                            error =
                                "Batch execution budget of $MAX_BATCH_DURATION_MS ms was exhausted; " +
                                    "remaining steps were not started",
                        )
                    stoppedAfterFailure = true
                    break
                }

                val startedAt = SystemClock.elapsedRealtime()
                try {
                    val before =
                        if (step.waitForUiStable) {
                            captureScreen()
                        } else {
                            null
                        }
                    executeAction(step.action)
                    val settled =
                        before?.let { waitForStableScreen(it, step.settleTimeoutMs) }
                    val durationMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                    val result =
                        RootControlStepResult(
                            index = index,
                            succeeded = settled?.stable ?: true,
                            durationMs = durationMs,
                            screenChanged = settled?.changed,
                            error =
                                settled?.takeUnless { it.stable }?.let {
                                    "The action was accepted, but the screen did not settle within " +
                                        "${step.settleTimeoutMs} ms"
                                },
                        )
                    results += result
                    if (!result.succeeded && stopOnFailure) {
                        stoppedAfterFailure = index < steps.lastIndex
                        break
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    results +=
                        RootControlStepResult(
                            index = index,
                            succeeded = false,
                            durationMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L),
                            screenChanged = null,
                            error = e.message ?: e.javaClass.simpleName,
                        )
                    if (stopOnFailure) {
                        stoppedAfterFailure = index < steps.lastIndex
                        break
                    }
                }
            }

            return RootControlBatchResult(results, stoppedAfterFailure)
        }

        private suspend fun executeAction(action: RootInputAction) {
            val connected = requireSession()
            val response = connected.request(RootControlWireProtocol.actionRequest(action))
            val operation =
                when (action) {
                    is RootInputAction.Tap -> RootControlWireProtocol.Operation.TAP
                    is RootInputAction.LongPress -> RootControlWireProtocol.Operation.LONG_PRESS
                    is RootInputAction.Swipe -> RootControlWireProtocol.Operation.SWIPE
                    is RootInputAction.TypeText -> RootControlWireProtocol.Operation.TYPE_TEXT
                    is RootInputAction.PressKey -> RootControlWireProtocol.Operation.PRESS_KEY
                    RootInputAction.Back -> RootControlWireProtocol.Operation.BACK
                    RootInputAction.Home -> RootControlWireProtocol.Operation.HOME
                    RootInputAction.Recents -> RootControlWireProtocol.Operation.RECENTS
                }
            val payload = RootControlWireProtocol.decodeResponse(response, operation)
            payload.readLong() // Agent-side completion timestamp.
            RootControlWireProtocol.requireNoTrailingBytes(payload)
        }

        private data class StabilityResult(
            val stable: Boolean,
            val changed: Boolean,
        )

        private suspend fun waitForStableScreen(
            before: RootScreenFrame,
            timeoutMs: Long,
        ): StabilityResult {
            val startedAt = SystemClock.elapsedRealtime()
            var previousFrame = fingerprint(captureScreen())
            val changed = similarity(fingerprint(before), previousFrame) < STABLE_SIMILARITY_PERCENT
            var consecutiveMatches = 0

            while (SystemClock.elapsedRealtime() - startedAt < timeoutMs) {
                delay(STABILITY_POLL_INTERVAL_MS)
                val currentFrame = fingerprint(captureScreen())
                if (similarity(previousFrame, currentFrame) >= STABLE_SIMILARITY_PERCENT) {
                    consecutiveMatches++
                    if (consecutiveMatches >= STABLE_FRAME_MATCHES_REQUIRED) {
                        return StabilityResult(stable = true, changed = changed)
                    }
                } else {
                    previousFrame = currentFrame
                    consecutiveMatches = 0
                }
            }

            return StabilityResult(stable = false, changed = changed)
        }

        private data class FrameFingerprint(
            val width: Int,
            val height: Int,
            val luminance: IntArray,
        )

        /** Samples a small grayscale grid to tolerate harmless PNG encoding differences and cursor flicker. */
        private fun fingerprint(frame: RootScreenFrame): FrameFingerprint {
            val bitmap =
                BitmapFactory.decodeByteArray(frame.image, 0, frame.image.size)
                    ?: throw RootControlAgentException("The root agent returned an unreadable screenshot")
            try {
                val samples = IntArray(FINGERPRINT_COLUMNS * FINGERPRINT_ROWS)
                var sample = 0
                for (row in 0 until FINGERPRINT_ROWS) {
                    val y = ((row + 0.5f) * bitmap.height / FINGERPRINT_ROWS).toInt().coerceIn(0, bitmap.height - 1)
                    for (column in 0 until FINGERPRINT_COLUMNS) {
                        val x =
                            ((column + 0.5f) * bitmap.width / FINGERPRINT_COLUMNS)
                                .toInt()
                                .coerceIn(0, bitmap.width - 1)
                        val pixel = bitmap.getPixel(x, y)
                        val red = (pixel shr 16) and 0xFF
                        val green = (pixel shr 8) and 0xFF
                        val blue = pixel and 0xFF
                        samples[sample++] = (red * 299 + green * 587 + blue * 114) / 1000
                    }
                }
                return FrameFingerprint(bitmap.width, bitmap.height, samples)
            } finally {
                bitmap.recycle()
            }
        }

        private fun similarity(
            first: FrameFingerprint,
            second: FrameFingerprint,
        ): Double {
            if (first.width != second.width || first.height != second.height) return 0.0
            var matching = 0
            for (index in first.luminance.indices) {
                if (kotlin.math.abs(first.luminance[index] - second.luminance[index]) <= PIXEL_LUMINANCE_TOLERANCE) {
                    matching++
                }
            }
            return matching * 100.0 / first.luminance.size
        }

        private fun requireSession(): RootControlAgentSession =
            session?.takeIf(RootControlAgentSession::isAlive)
                ?: throw RootControlAgentException("KernelSU root agent is not connected")

        private suspend fun disconnectLocked() {
            val old = session
            session = null
            currentStatus = RootControlStatus.NotConnected
            if (old != null) withContext(Dispatchers.IO) { old.close() }
        }

        private companion object {
            const val ROOT_UID = 0
            const val ANDROID_SHELL_UID = 2000
            const val ROOT_CONTROL_BATCH_ENABLED = true
            const val ROOT_CONTROL_STABILITY_ENABLED = true
        }
    }
