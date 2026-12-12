@file:Suppress("TooManyFunctions")

package com.danielealbano.androidremotecontrolmcp.mcp.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.mcp.RootControlToolDeps
import com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootControlBackend
import com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootControlBatchResult
import com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootControlStatus
import com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootControlStep
import com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootControlStepResult
import com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootInputAction
import com.danielealbano.androidremotecontrolmcp.services.rootcontrol.RootUiHierarchyParser
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val MAX_ROOT_BATCH_STEPS = 64
private const val ROOT_SCREEN_MAX_DIMENSION = 1600
private const val ROOT_SCREEN_JPEG_QUALITY = 82
private const val ROOT_BATCH_DEFAULT_SETTLE_MS = 3000L
private const val MIN_ROOT_SETTLE_TIMEOUT_MS = 100L
private const val MAX_ROOT_SETTLE_TIMEOUT_MS = 15_000L

/**
 * Registers independent KernelSU visual-control tools.
 *
 * These tools do not call the app AccessibilityService, its node cache, or ShellBackend.
 * Root authorization is requested only by the explicit root_connect tool.
 */
fun registerRootControlTools(
    registrar: LoggedToolRegistrar,
    deps: RootControlToolDeps,
    toolNamePrefix: String,
    perms: ToolPermissionsConfig,
) {
    if (perms.isToolEnabled(RootControlStatusTool.TOOL_NAME)) {
        RootControlStatusTool(deps.backend).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(RootControlConnectTool.TOOL_NAME)) {
        RootControlConnectTool(deps.backend).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(RootControlDisconnectTool.TOOL_NAME)) {
        RootControlDisconnectTool(deps.backend).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(RootGetScreenTool.TOOL_NAME)) {
        RootGetScreenTool(deps).register(registrar, toolNamePrefix)
    }

    RootControlActionTool(deps.backend).register(registrar, toolNamePrefix, perms)
    if (perms.isToolEnabled(RootControlBatchTool.TOOL_NAME)) {
        RootControlBatchTool(deps.backend).register(registrar, toolNamePrefix)
    }
}

private class RootControlStatusTool(
    private val backend: RootControlBackend,
) {
    fun register(
        registrar: LoggedToolRegistrar,
        prefix: String,
    ) {
        registrar.addTool(
            toolName = TOOL_NAME,
            name = "$prefix$TOOL_NAME",
            description =
                "Reports whether the independent KernelSU root-control agent is connected and which capabilities " +
                    "it exposes. Does not request root permission.",
            inputSchema = emptySchema(),
        ) { _ ->
            when (val status = backend.status()) {
                RootControlStatus.NotConnected -> {
                    McpToolUtils.textResult(
                        "KernelSU root-control agent is not connected. Call ${prefix}root_connect to request " +
                            "authorization and start it.",
                    )
                }

                RootControlStatus.RootPermissionNotGranted -> {
                    McpToolUtils.textResult("KernelSU root permission has not been granted to this app.")
                }

                is RootControlStatus.Ready -> {
                    McpToolUtils.textResult(
                        "KernelSU root-control agent ready: version=${status.agentVersion}, uid=${status.rootUid}, " +
                            "capabilities=${status.capabilities.joinToString { it.name.lowercase() }}",
                    )
                }

                is RootControlStatus.Unavailable -> {
                    McpToolUtils.textResult("KernelSU root-control agent unavailable: ${status.reason}")
                }
            }
        }
    }

    companion object {
        const val TOOL_NAME = "root_control_status"
    }
}

private class RootControlConnectTool(
    private val backend: RootControlBackend,
) {
    fun register(
        registrar: LoggedToolRegistrar,
        prefix: String,
    ) {
        registrar.addTool(
            toolName = TOOL_NAME,
            name = "$prefix$TOOL_NAME",
            description =
                "Requests the user's KernelSU authorization and starts the dedicated root-control agent. This is " +
                    "separate from the app's Shell tools. No arbitrary shell command is executed.",
            inputSchema = emptySchema(),
        ) { _ ->
            when (val status = backend.connect()) {
                is RootControlStatus.Ready -> {
                    McpToolUtils.textResult(
                        "KernelSU root-control agent connected: version=${status.agentVersion}, uid=${status.rootUid}, " +
                            "capabilities=${status.capabilities.joinToString { it.name.lowercase() }}",
                    )
                }

                RootControlStatus.NotConnected -> {
                    throw McpToolException.PermissionDenied("KernelSU root-control agent did not connect")
                }

                RootControlStatus.RootPermissionNotGranted -> {
                    throw McpToolException.PermissionDenied("KernelSU root permission was not granted to this app")
                }

                is RootControlStatus.Unavailable -> {
                    throw McpToolException.ActionFailed(
                        "KernelSU root-control agent unavailable: ${status.reason}",
                    )
                }
            }
        }
    }

    companion object {
        const val TOOL_NAME = "root_connect"
    }
}

private class RootControlDisconnectTool(
    private val backend: RootControlBackend,
) {
    fun register(
        registrar: LoggedToolRegistrar,
        prefix: String,
    ) {
        registrar.addTool(
            toolName = TOOL_NAME,
            name = "$prefix$TOOL_NAME",
            description =
                "Stops the dedicated KernelSU root-control agent and closes its private app-to-agent channel.",
            inputSchema = emptySchema(),
        ) { _ ->
            backend.disconnect()
            McpToolUtils.textResult("KernelSU root-control agent disconnected")
        }
    }

    companion object {
        const val TOOL_NAME = "root_disconnect"
    }
}

private class RootGetScreenTool(
    private val deps: RootControlToolDeps,
) {
    private val hierarchyParser = RootUiHierarchyParser()

    suspend fun execute(arguments: JsonObject?): CallToolResult {
        val ready = requireReady(deps.backend)
        val includeHierarchy = McpToolUtils.optionalBoolean(arguments, PARAM_INCLUDE_HIERARCHY, false)
        val privacyConfig = deps.privacyModeManager.currentConfig()

        // Privacy Mode requires semantic nodes so sensitive regions can be masked before image encoding.
        val hierarchy =
            if (includeHierarchy || privacyConfig.enabled) {
                deps.backend.captureUiHierarchy()
            } else {
                null
            }
        if (privacyConfig.enabled && hierarchy == null) {
            throw McpToolException.PrivacyModeUnavailable(
                "Privacy Mode is enabled but the root agent cannot read a UI hierarchy to identify and mask " +
                    "sensitive screen regions. The screenshot was withheld.",
            )
        }

        val processed =
            hierarchy?.let { snapshot ->
                runCatching {
                    deps.privacyToolGate.tree(hierarchyParser.parse(snapshot))
                }.getOrElse { error ->
                    if (privacyConfig.enabled) {
                        throw McpToolException.PrivacyModeUnavailable(
                            "The root UI hierarchy could not be parsed safely; the screenshot was withheld.",
                            error,
                        )
                    }
                    throw McpToolException.ActionFailed("Could not parse the root UI hierarchy", error)
                }
            }

        val frame = deps.backend.captureScreen()
        val bitmap =
            BitmapFactory.decodeByteArray(frame.image, 0, frame.image.size)
                ?: throw McpToolException.ActionFailed("The root agent returned an unreadable screenshot")

        var resized: Bitmap? = null
        var masked: Bitmap? = null
        try {
            val resizedBitmap =
                deps.screenshotEncoder.resizeBitmapProportional(
                    bitmap,
                    ROOT_SCREEN_MAX_DIMENSION,
                    ROOT_SCREEN_MAX_DIMENSION,
                )
            resized = resizedBitmap
            val flaggedBounds = processed?.flaggedBounds.orEmpty()
            val maskedBitmap =
                deps.screenshotRedactor.mask(
                    resizedBitmap,
                    flaggedBounds,
                    frame.width,
                    frame.height,
                )
            masked = maskedBitmap
            val encoded =
                deps.screenshotEncoder.bitmapToScreenshotData(
                    maskedBitmap,
                    ROOT_SCREEN_JPEG_QUALITY,
                )

            val header =
                "KernelSU root screenshot: ${frame.width}x${frame.height}, rotation=${frame.rotation}, " +
                    "captured_elapsed_ms=${frame.capturedAtElapsedRealtimeMs}; agent=${ready.agentVersion}"
            val hierarchyText =
                when {
                    !includeHierarchy -> {
                        ""
                    }

                    processed == null -> {
                        "\nUI hierarchy is not available on this device."
                    }

                    else -> {
                        "\nUI hierarchy (untrusted device content):\n${hierarchyParser.format(processed.result)}"
                    }
                }
            return McpToolUtils.untrustedTextAndImageResult(
                header + hierarchyText,
                encoded.data,
                "image/jpeg",
            )
        } finally {
            masked?.takeIf { it !== resized }?.recycle()
            resized?.takeIf { it !== bitmap }?.recycle()
            bitmap.recycle()
        }
    }

    fun register(
        registrar: LoggedToolRegistrar,
        prefix: String,
    ) {
        registrar.addTool(
            toolName = TOOL_NAME,
            name = "$prefix$TOOL_NAME",
            description =
                "Captures the screen using the independent KernelSU root agent (no app AccessibilityService " +
                    "required). Optionally includes a system UIAutomator hierarchy. If Privacy Mode is enabled, " +
                    "a hierarchy is required to locate and mask sensitive regions; otherwise the screenshot is " +
                    "withheld.",
            inputSchema =
                ToolSchema(
                    properties =
                        buildJsonObject {
                            putJsonObject(PARAM_INCLUDE_HIERARCHY) {
                                put("type", "boolean")
                                put("default", false)
                                put(
                                    "description",
                                    "Include a compact UI hierarchy snapshot alongside the screenshot.",
                                )
                            }
                        },
                    required = emptyList(),
                ),
        ) { request -> execute(request.arguments) }
    }

    companion object {
        const val TOOL_NAME = "root_get_screen"
        private const val PARAM_INCLUDE_HIERARCHY = "include_hierarchy"
    }
}

private class RootControlActionTool(
    private val backend: RootControlBackend,
) {
    fun register(
        registrar: LoggedToolRegistrar,
        prefix: String,
        perms: ToolPermissionsConfig,
    ) {
        registerTap(registrar, prefix, perms)
        registerLongPress(registrar, prefix, perms)
        registerSwipe(registrar, prefix, perms)
        registerTypeText(registrar, prefix, perms)
        registerPressKey(registrar, prefix, perms)
    }

    private fun registerTap(
        registrar: LoggedToolRegistrar,
        prefix: String,
        perms: ToolPermissionsConfig,
    ) {
        if (!perms.isToolEnabled(TOOL_TAP)) return
        registrar.addTool(
            toolName = TOOL_TAP,
            name = "$prefix$TOOL_TAP",
            description =
                "Injects a tap through Android's privileged input system. Coordinates are normalized fractions " +
                    "of the logical screen (0.0 to 1.0), independent of resolution and density. Does not use the " +
                    "app AccessibilityService.",
            inputSchema = coordinateSchema("Tap X", "Tap Y"),
        ) { request ->
            perform(
                RootInputAction.Tap(
                    requireCoordinate(request.arguments, "x"),
                    requireCoordinate(request.arguments, "y"),
                ),
            )
        }
    }

    private fun registerLongPress(
        registrar: LoggedToolRegistrar,
        prefix: String,
        perms: ToolPermissionsConfig,
    ) {
        if (!perms.isToolEnabled(TOOL_LONG_PRESS)) return
        registrar.addTool(
            toolName = TOOL_LONG_PRESS,
            name = "$prefix$TOOL_LONG_PRESS",
            description =
                "Injects a long press through Android's privileged input system. Coordinates are normalized " +
                    "fractions (0.0 to 1.0); duration_ms must be between 300 and 10000.",
            inputSchema =
                ToolSchema(
                    properties =
                        buildJsonObject {
                            putCoordinateProperty("x", "Normalized X coordinate")
                            putCoordinateProperty("y", "Normalized Y coordinate")
                            putJsonObject("duration_ms") {
                                put("type", "integer")
                                put("default", 1000)
                                put("description", "Press duration in milliseconds (300 to 10000)")
                            }
                        },
                    required = listOf("x", "y"),
                ),
        ) { request ->
            val args = request.arguments
            perform(
                RootInputAction.LongPress(
                    requireCoordinate(args, "x"),
                    requireCoordinate(args, "y"),
                    McpToolUtils.optionalLong(args, "duration_ms", 1000L),
                ),
            )
        }
    }

    private fun registerSwipe(
        registrar: LoggedToolRegistrar,
        prefix: String,
        perms: ToolPermissionsConfig,
    ) {
        if (!perms.isToolEnabled(TOOL_SWIPE)) return
        registrar.addTool(
            toolName = TOOL_SWIPE,
            name = "$prefix$TOOL_SWIPE",
            description =
                "Injects a swipe through Android's privileged input system. All coordinates are normalized " +
                    "fractions (0.0 to 1.0); duration_ms must be between 50 and 10000.",
            inputSchema =
                ToolSchema(
                    properties =
                        buildJsonObject {
                            putCoordinateProperty("from_x", "Normalized start X")
                            putCoordinateProperty("from_y", "Normalized start Y")
                            putCoordinateProperty("to_x", "Normalized end X")
                            putCoordinateProperty("to_y", "Normalized end Y")
                            putJsonObject("duration_ms") {
                                put("type", "integer")
                                put("default", 300)
                                put("description", "Swipe duration in milliseconds (50 to 10000)")
                            }
                        },
                    required = listOf("from_x", "from_y", "to_x", "to_y"),
                ),
        ) { request ->
            val args = request.arguments
            perform(
                RootInputAction.Swipe(
                    requireCoordinate(args, "from_x"),
                    requireCoordinate(args, "from_y"),
                    requireCoordinate(args, "to_x"),
                    requireCoordinate(args, "to_y"),
                    McpToolUtils.optionalLong(args, "duration_ms", 300L),
                ),
            )
        }
    }

    private fun registerTypeText(
        registrar: LoggedToolRegistrar,
        prefix: String,
        perms: ToolPermissionsConfig,
    ) {
        if (!perms.isToolEnabled(TOOL_TYPE_TEXT)) return
        registrar.addTool(
            toolName = TOOL_TYPE_TEXT,
            name = "$prefix$TOOL_TYPE_TEXT",
            description =
                "Types text through Android's privileged key-event injection using the current virtual keyboard " +
                    "mapping. Text must be encodable by the active Android KeyCharacterMap; maximum length is " +
                    "16384 characters.",
            inputSchema =
                ToolSchema(
                    properties =
                        buildJsonObject {
                            putJsonObject("text") {
                                put("type", "string")
                                put("description", "Text to type")
                            }
                        },
                    required = listOf("text"),
                ),
        ) { request ->
            perform(
                RootInputAction.TypeText(McpToolUtils.requireString(request.arguments, "text")),
            )
        }
    }

    private fun registerPressKey(
        registrar: LoggedToolRegistrar,
        prefix: String,
        perms: ToolPermissionsConfig,
    ) {
        if (!perms.isToolEnabled(TOOL_PRESS_KEY)) return
        registrar.addTool(
            toolName = TOOL_PRESS_KEY,
            name = "$prefix$TOOL_PRESS_KEY",
            description = "Injects a key press by Android key code using the independent KernelSU input backend.",
            inputSchema =
                ToolSchema(
                    properties =
                        buildJsonObject {
                            putJsonObject("key_code") {
                                put("type", "integer")
                                put("description", "Android KeyEvent key code (0 to 1000)")
                            }
                        },
                    required = listOf("key_code"),
                ),
        ) { request ->
            perform(
                RootInputAction.PressKey(McpToolUtils.requireInt(request.arguments, "key_code")),
            )
        }
    }

    private suspend fun perform(action: RootInputAction): CallToolResult {
        requireReady(backend)
        val result = backend.perform(action)
        return McpToolUtils.textResult(formatStepResult(result))
    }

    companion object {
        const val TOOL_TAP = "root_tap"
        const val TOOL_LONG_PRESS = "root_long_press"
        const val TOOL_SWIPE = "root_swipe"
        const val TOOL_TYPE_TEXT = "root_type_text"
        const val TOOL_PRESS_KEY = "root_press_key"
    }
}

private class RootControlBatchTool(
    private val backend: RootControlBackend,
) {
    suspend fun execute(arguments: JsonObject?): CallToolResult {
        requireReady(backend)
        val values =
            arguments?.get("steps") as? JsonArray
                ?: throw McpToolException.InvalidParams("Parameter 'steps' must be an array")
        if (values.isEmpty()) {
            throw McpToolException.InvalidParams("Parameter 'steps' must not be empty")
        }
        if (values.size > MAX_ROOT_BATCH_STEPS) {
            throw McpToolException.InvalidParams(
                "Parameter 'steps' must have at most $MAX_ROOT_BATCH_STEPS items",
            )
        }

        val steps =
            values.mapIndexed { index, element ->
                val obj =
                    runCatching { element.jsonObject }.getOrElse {
                        throw McpToolException.InvalidParams("Step $index must be an object")
                    }
                val action = parseAction(obj, index)
                val settleTimeoutMs =
                    McpToolUtils.optionalLong(obj, "settle_timeout_ms", ROOT_BATCH_DEFAULT_SETTLE_MS)
                if (settleTimeoutMs !in MIN_ROOT_SETTLE_TIMEOUT_MS..MAX_ROOT_SETTLE_TIMEOUT_MS) {
                    throw McpToolException.InvalidParams(
                        "Step $index settle_timeout_ms must be between " +
                            "$MIN_ROOT_SETTLE_TIMEOUT_MS and $MAX_ROOT_SETTLE_TIMEOUT_MS",
                    )
                }
                RootControlStep(
                    action = action,
                    waitForUiStable = McpToolUtils.optionalBoolean(obj, "wait_for_stable", true),
                    settleTimeoutMs = settleTimeoutMs,
                )
            }
        val stopOnFailure = McpToolUtils.optionalBoolean(arguments, "stop_on_failure", true)
        val result = backend.performBatch(steps, stopOnFailure)
        return McpToolUtils.untrustedTextResult(formatBatchResult(result))
    }

    fun register(
        registrar: LoggedToolRegistrar,
        prefix: String,
    ) {
        registrar.addTool(
            toolName = TOOL_NAME,
            name = "$prefix$TOOL_NAME",
            description =
                "Executes up to $MAX_ROOT_BATCH_STEPS typed root-control operations in one agent session. " +
                    "Each step can wait for screenshot-based UI stability before the next action; stop_on_failure " +
                    "defaults to true. Coordinates are normalized fractions (0.0 to 1.0).",
            inputSchema = rootBatchSchema(),
        ) { request -> execute(request.arguments) }
    }

    private fun parseAction(
        args: JsonObject,
        index: Int,
    ): RootInputAction {
        val type = McpToolUtils.requireString(args, "type")
        return try {
            when (type) {
                "tap" -> {
                    RootInputAction.Tap(
                        requireCoordinate(args, "x"),
                        requireCoordinate(args, "y"),
                    )
                }

                "long_press" -> {
                    RootInputAction.LongPress(
                        requireCoordinate(args, "x"),
                        requireCoordinate(args, "y"),
                        McpToolUtils.optionalLong(args, "duration_ms", 1000L),
                    )
                }

                "swipe" -> {
                    RootInputAction.Swipe(
                        requireCoordinate(args, "from_x"),
                        requireCoordinate(args, "from_y"),
                        requireCoordinate(args, "to_x"),
                        requireCoordinate(args, "to_y"),
                        McpToolUtils.optionalLong(args, "duration_ms", 300L),
                    )
                }

                "type_text" -> {
                    RootInputAction.TypeText(McpToolUtils.requireString(args, "text"))
                }

                "press_key" -> {
                    RootInputAction.PressKey(McpToolUtils.requireInt(args, "key_code"))
                }

                "back" -> {
                    RootInputAction.Back
                }

                "home" -> {
                    RootInputAction.Home
                }

                "recents" -> {
                    RootInputAction.Recents
                }

                else -> {
                    throw McpToolException.InvalidParams("Unsupported action type '$type' in step $index")
                }
            }
        } catch (e: IllegalArgumentException) {
            throw McpToolException.InvalidParams("Invalid action in step $index: ${e.message}")
        }
    }

    companion object {
        const val TOOL_NAME = "root_batch"
    }
}

private fun rootBatchSchema(): ToolSchema =
    ToolSchema(
        properties =
            buildJsonObject {
                putJsonObject("steps") {
                    put("type", "array")
                    put("minItems", 1)
                    put("maxItems", MAX_ROOT_BATCH_STEPS)
                    put("description", "Ordered sequence of typed root-control actions")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("type") {
                                put("type", "string")
                                put(
                                    "enum",
                                    buildJsonArray {
                                        add(JsonPrimitive("tap"))
                                        add(JsonPrimitive("long_press"))
                                        add(JsonPrimitive("swipe"))
                                        add(JsonPrimitive("type_text"))
                                        add(JsonPrimitive("press_key"))
                                        add(JsonPrimitive("back"))
                                        add(JsonPrimitive("home"))
                                        add(JsonPrimitive("recents"))
                                    },
                                )
                            }
                            putCoordinateSchema("x")
                            putCoordinateSchema("y")
                            putCoordinateSchema("from_x")
                            putCoordinateSchema("from_y")
                            putCoordinateSchema("to_x")
                            putCoordinateSchema("to_y")
                            putJsonObject("duration_ms") {
                                put("type", "integer")
                            }
                            putJsonObject("text") {
                                put("type", "string")
                            }
                            putJsonObject("key_code") {
                                put("type", "integer")
                            }
                            putJsonObject("wait_for_stable") {
                                put("type", "boolean")
                                put("default", true)
                            }
                            putJsonObject("settle_timeout_ms") {
                                put("type", "integer")
                                put("default", ROOT_BATCH_DEFAULT_SETTLE_MS)
                            }
                        }
                        put(
                            "required",
                            buildJsonArray {
                                add(JsonPrimitive("type"))
                            },
                        )
                    }
                }
                putJsonObject("stop_on_failure") {
                    put("type", "boolean")
                    put("default", true)
                }
            },
        required = listOf("steps"),
    )

private fun kotlinx.serialization.json.JsonObjectBuilder.putCoordinateSchema(name: String) {
    putJsonObject(name) {
        put("type", "number")
        put("minimum", 0.0)
        put("maximum", 1.0)
    }
}

private suspend fun requireReady(backend: RootControlBackend): RootControlStatus.Ready =
    when (val status = runCatching { backend.status() }.getOrNull()) {
        is RootControlStatus.Ready -> {
            status
        }

        RootControlStatus.NotConnected -> {
            throw McpToolException.PermissionDenied(
                "KernelSU root-control agent is not connected; call the root_connect tool first.",
            )
        }

        RootControlStatus.RootPermissionNotGranted -> {
            throw McpToolException.PermissionDenied("KernelSU root permission has not been granted to this app.")
        }

        is RootControlStatus.Unavailable -> {
            throw McpToolException.ActionFailed("KernelSU root-control agent unavailable: ${status.reason}")
        }

        null -> {
            throw McpToolException.PermissionDenied("Could not read KernelSU root-control status")
        }
    }

private fun requireCoordinate(
    args: JsonObject?,
    name: String,
): Double {
    val value = McpToolUtils.requireFloat(args, name).toDouble()
    if (!value.isFinite() || value !in 0.0..1.0) {
        throw McpToolException.InvalidParams("Parameter '$name' must be between 0.0 and 1.0")
    }
    return value
}

private fun coordinateSchema(
    xDescription: String,
    yDescription: String,
): ToolSchema =
    ToolSchema(
        properties =
            buildJsonObject {
                putCoordinateProperty("x", xDescription)
                putCoordinateProperty("y", yDescription)
            },
        required = listOf("x", "y"),
    )

private fun kotlinx.serialization.json.JsonObjectBuilder.putCoordinateProperty(
    name: String,
    description: String,
) {
    putJsonObject(name) {
        put("type", "number")
        put("minimum", 0.0)
        put("maximum", 1.0)
        put("description", description)
    }
}

private fun emptySchema(): ToolSchema =
    ToolSchema(
        properties = buildJsonObject {},
        required = emptyList(),
    )

private fun formatStepResult(result: RootControlStepResult): String =
    buildString {
        append("step=${result.index}, succeeded=${result.succeeded}, duration_ms=${result.durationMs}")
        result.screenChanged?.let { append(", screen_changed=$it") }
        result.error?.let { append(", error=$it") }
    }

private fun formatBatchResult(result: RootControlBatchResult): String =
    buildString {
        append(
            "root batch succeeded=${result.succeeded}, steps=${result.steps.size}, " +
                "stopped_after_failure=${result.stoppedAfterFailure}",
        )
        result.steps.forEach { step ->
            append('\n')
            append(formatStepResult(step))
        }
    }
