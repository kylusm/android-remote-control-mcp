package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

private const val MAX_ROOT_INPUT_TEXT_LENGTH = 16_384
private const val MAX_ROOT_ANDROID_KEY_CODE = 1000

/**
 * Capabilities exposed by the optional KernelSU privileged control agent.
 *
 * This API is deliberately independent from ShellBackend: callers can request only typed device-control
 * operations; they cannot submit arbitrary shell commands or executable paths.
 */
enum class RootControlCapability {
    SCREEN_CAPTURE,
    INPUT_INJECTION,
    UI_HIERARCHY,
    UI_STABILITY_DETECTION,
    BATCH_OPERATIONS,
}

sealed interface RootControlStatus {
    data object NotConnected : RootControlStatus

    data object RootPermissionNotGranted : RootControlStatus

    data class Ready(
        val agentVersion: String,
        val rootUid: Int,
        val capabilities: Set<RootControlCapability>,
    ) : RootControlStatus

    data class Unavailable(
        val reason: String,
    ) : RootControlStatus
}

/**
 * A frame returned by the privileged screenshot provider.
 *
 * The byte array contains encoded image data (JPEG or PNG). Dimensions and rotation describe the same
 * logical display coordinate space used by [RootInputAction].
 */
data class RootScreenFrame(
    val image: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val capturedAtElapsedRealtimeMs: Long,
) {
    init {
        require(image.isNotEmpty()) { "Screenshot image must not be empty" }
        require(mimeType == "image/jpeg" || mimeType == "image/png") { "Unsupported screenshot MIME type" }
        require(width > 0 && height > 0) { "Screenshot dimensions must be positive" }
        require(rotation in 0..3) { "Display rotation must be between 0 and 3" }
    }
}

/**
 * Optional semantic information from the system UI automation bridge.
 *
 * This is not the app's AccessibilityService tree. It is a best-effort system-side hierarchy snapshot;
 * visual perception must continue to work when this capability is absent.
 */
data class RootUiHierarchy(
    val xml: String,
    val capturedAtElapsedRealtimeMs: Long,
) {
    init {
        require(xml.isNotBlank()) { "UI hierarchy must not be blank" }
    }
}

/**
 * Typed, coordinate-based operations supported by the privileged control agent.
 * Coordinates are normalized to the current logical display (0.0..1.0), avoiding assumptions about
 * device resolution, density, or screenshot resizing.
 */
sealed interface RootInputAction {
    data class Tap(
        val x: Double,
        val y: Double,
    ) : RootInputAction {
        init {
            requireNormalized(x, "x")
            requireNormalized(y, "y")
        }
    }

    data class LongPress(
        val x: Double,
        val y: Double,
        val durationMs: Long,
    ) : RootInputAction {
        init {
            requireNormalized(x, "x")
            requireNormalized(y, "y")
            require(durationMs in 300L..10_000L) { "Long-press duration must be between 300 and 10000 ms" }
        }
    }

    data class Swipe(
        val fromX: Double,
        val fromY: Double,
        val toX: Double,
        val toY: Double,
        val durationMs: Long,
    ) : RootInputAction {
        init {
            requireNormalized(fromX, "fromX")
            requireNormalized(fromY, "fromY")
            requireNormalized(toX, "toX")
            requireNormalized(toY, "toY")
            require(durationMs in 50L..10_000L) { "Swipe duration must be between 50 and 10000 ms" }
        }
    }

    data class TypeText(
        val text: String,
    ) : RootInputAction {
        init {
            require(text.isNotEmpty()) { "Text must not be empty" }
            require(text.length <= MAX_ROOT_INPUT_TEXT_LENGTH) { "Text must not exceed $MAX_ROOT_INPUT_TEXT_LENGTH characters" }
            require('\u0000' !in text) { "Text must not contain NUL characters" }
        }
    }

    data class PressKey(
        val keyCode: Int,
    ) : RootInputAction {
        init {
            require(keyCode in 0..MAX_ROOT_ANDROID_KEY_CODE) { "Key code is outside the supported range" }
        }
    }

    data object Back : RootInputAction

    data object Home : RootInputAction

    data object Recents : RootInputAction

    companion object {
        private const val MAX_TEXT_LENGTH = 16_384
        private const val MAX_ANDROID_KEY_CODE = 1000
    }
}

data class RootControlStep(
    val action: RootInputAction,
    /** Wait for a stable screen after the action before starting the next step. */
    val waitForUiStable: Boolean = true,
    /** Maximum time to wait for the visual state to settle. */
    val settleTimeoutMs: Long = 3_000L,
) {
    init {
        require(settleTimeoutMs in 100L..15_000L) { "Settle timeout must be between 100 and 15000 ms" }
    }
}

data class RootControlStepResult(
    val index: Int,
    val succeeded: Boolean,
    val durationMs: Long,
    val screenChanged: Boolean?,
    val error: String? = null,
)

data class RootControlBatchResult(
    val steps: List<RootControlStepResult>,
    val stoppedAfterFailure: Boolean,
) {
    val succeeded: Boolean
        get() = steps.isNotEmpty() && steps.all { it.succeeded }
}

/**
 * High-level contract for the KernelSU control agent.
 *
 * Implementations own the privileged IPC transport and must authenticate the app/agent session.
 * The API intentionally has no "run command", arbitrary path, or raw script operation.
 */
interface RootControlBackend {
    /** Requests a KernelSU grant and starts the private root agent session. */
    suspend fun connect(): RootControlStatus

    suspend fun disconnect()

    suspend fun status(): RootControlStatus

    suspend fun captureScreen(): RootScreenFrame

    /** Returns null when this device/agent cannot provide a semantic hierarchy snapshot. */
    suspend fun captureUiHierarchy(): RootUiHierarchy?

    suspend fun perform(action: RootInputAction): RootControlStepResult

    /**
     * Runs a bounded sequence in one agent session. Per-step results and visual settle checks avoid
     * the round-trip overhead of one MCP call per tap while retaining checkpoints for recovery.
     */
    suspend fun performBatch(
        steps: List<RootControlStep>,
        stopOnFailure: Boolean = true,
    ): RootControlBatchResult
}

private fun requireNormalized(
    value: Double,
    name: String,
) {
    require(value.isFinite() && value in 0.0..1.0) { "$name must be finite and between 0.0 and 1.0" }
}
