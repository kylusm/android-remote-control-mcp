package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

import android.util.Xml
import com.danielealbano.androidremotecontrolmcp.services.accessibility.AccessibilityNodeData
import com.danielealbano.androidremotecontrolmcp.services.accessibility.BoundsData
import com.danielealbano.androidremotecontrolmcp.services.accessibility.MultiWindowResult
import com.danielealbano.androidremotecontrolmcp.services.accessibility.WindowData
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

private const val ROOT_NODE_PARENT_ID = "root"
private const val ROOT_WINDOW_ID = 0
private const val MAX_XML_NODE_DEPTH = 100
private const val MAX_XML_NODES = 20_000
private const val MAX_FORMATTED_NODES = 300
private const val MAX_TEXT_CHARS = 160

/**
 * Converts the optional Android UiAutomator dump into the existing serializable node model.
 *
 * The result is used for privacy masking and as semantic context alongside the primary screenshot.
 * Visual screenshot/input control never depends on this parser being available.
 */
internal class RootUiHierarchyParser {
    fun parse(hierarchy: RootUiHierarchy): MultiWindowResult {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(StringReader(hierarchy.xml))

        var root: AccessibilityNodeData? = null
        var packageName: String? = null
        var nodeCount = 0

        while (parser.eventType != XmlPullParser.END_DOCUMENT && root == null) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == NODE_TAG) {
                packageName = parser.getAttributeValue(null, ATTR_PACKAGE)?.takeIf(String::isNotBlank)
                root =
                    parseNode(
                        parser = parser,
                        depth = 0,
                        index = 0,
                        parentId = ROOT_NODE_PARENT_ID,
                    ) {
                        nodeCount++
                        require(nodeCount <= MAX_XML_NODES) { "UI hierarchy contains too many nodes" }
                    }
            } else {
                parser.next()
            }
        }

        val tree = root ?: throw IllegalArgumentException("UI hierarchy does not contain a node")
        return MultiWindowResult(
            windows =
                listOf(
                    WindowData(
                        windowId = ROOT_WINDOW_ID,
                        windowType = "APPLICATION",
                        packageName = packageName,
                        title = null,
                        layer = 0,
                        focused = true,
                        tree = tree,
                    ),
                ),
        )
    }

    fun format(
        result: MultiWindowResult,
        maxNodes: Int = MAX_FORMATTED_NODES,
    ): String {
        require(maxNodes in 1..MAX_FORMATTED_NODES) { "Formatted node limit is invalid" }
        val lines = ArrayList<String>(minOf(maxNodes, 64))
        result.windows.forEachIndexed { windowIndex, window ->
            lines += "window[$windowIndex] type=${window.windowType} package=${window.packageName.orEmpty()}"
            appendNodeLines(window.tree, depth = 0, lines, maxNodes)
            if (lines.size >= maxNodes) return@forEachIndexed
        }
        return lines.joinToString("\n")
    }

    private fun appendNodeLines(
        node: AccessibilityNodeData,
        depth: Int,
        lines: MutableList<String>,
        maxNodes: Int,
    ) {
        if (lines.size >= maxNodes) return
        val label =
            listOfNotNull(
                node.text?.takeIf(String::isNotBlank)?.let { "text=\"${it.take(MAX_TEXT_CHARS)}\"" },
                node.contentDescription?.takeIf(String::isNotBlank)?.let {
                    "desc=\"${it.take(MAX_TEXT_CHARS)}\""
                },
                node.hintText?.takeIf(String::isNotBlank)?.let { "hint=\"${it.take(MAX_TEXT_CHARS)}\"" },
                node.webRole?.takeIf(String::isNotBlank)?.let { "role=$it" },
            ).joinToString(" ")
        val flags =
            listOfNotNull(
                "clickable".takeIf { node.clickable },
                "long-clickable".takeIf { node.longClickable },
                "scrollable".takeIf { node.scrollable },
                "editable".takeIf { node.editable },
                "password".takeIf { node.isPassword },
                "disabled".takeIf { !node.enabled },
            ).joinToString(",")
        val line =
            buildString {
                append("  ".repeat(depth))
                append(node.id)
                append(' ')
                append(node.className.orEmpty())
                append(" bounds=[${node.bounds.left},${node.bounds.top}]")
                append("[${node.bounds.right},${node.bounds.bottom}]")
                if (label.isNotEmpty()) {
                    append(' ')
                    append(label)
                }
                if (flags.isNotEmpty()) {
                    append(" flags=")
                    append(flags)
                }
            }
        lines += line
        node.children.forEach { child ->
            if (lines.size < maxNodes) appendNodeLines(child, depth + 1, lines, maxNodes)
        }
    }

    private fun parseNode(
        parser: XmlPullParser,
        depth: Int,
        index: Int,
        parentId: String,
        onNode: () -> Unit,
    ): AccessibilityNodeData {
        require(depth <= MAX_XML_NODE_DEPTH) { "UI hierarchy exceeds the maximum node depth" }
        onNode()
        val className = parser.getAttributeValue(null, ATTR_CLASS)
        val text = parser.getAttributeValue(null, ATTR_TEXT)?.takeIf(String::isNotEmpty)
        val description = parser.getAttributeValue(null, ATTR_CONTENT_DESC)?.takeIf(String::isNotEmpty)
        val resourceId = parser.getAttributeValue(null, ATTR_RESOURCE_ID)?.takeIf(String::isNotEmpty)
        val bounds = parseRootUiHierarchyBounds(parser.getAttributeValue(null, ATTR_BOUNDS))
        val clickable = parser.booleanAttribute(ATTR_CLICKABLE)
        val longClickable = parser.booleanAttribute(ATTR_LONG_CLICKABLE)
        val focusable = parser.booleanAttribute(ATTR_FOCUSABLE)
        val scrollable = parser.booleanAttribute(ATTR_SCROLLABLE)
        val editable =
            parser.booleanAttribute(ATTR_EDITABLE) ||
                className?.contains("EditText", ignoreCase = true) == true
        val password = parser.booleanAttribute(ATTR_PASSWORD)
        val enabled = parser.booleanAttribute(ATTR_ENABLED, default = true)
        val visible = parser.booleanAttribute(ATTR_DISPLAYED, default = true)
        val hint = parser.getAttributeValue(null, ATTR_HINT)?.takeIf(String::isNotEmpty)
        val nodeId = generateNodeId(resourceId, className, bounds, depth, index, parentId)
        val children = ArrayList<AccessibilityNodeData>()

        while (true) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == NODE_TAG) {
                        children +=
                            parseNode(
                                parser = parser,
                                depth = depth + 1,
                                index = children.size,
                                parentId = nodeId,
                                onNode = onNode,
                            )
                    } else {
                        skipCurrentTag(parser)
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name == NODE_TAG) break
                }

                XmlPullParser.END_DOCUMENT -> {
                    throw IllegalArgumentException("UI hierarchy XML ended unexpectedly")
                }
            }
        }

        return AccessibilityNodeData(
            id = nodeId,
            className = className,
            text = text,
            contentDescription = description,
            resourceId = resourceId,
            bounds = bounds,
            clickable = clickable,
            longClickable = longClickable,
            focusable = focusable,
            scrollable = scrollable,
            editable = editable,
            isPassword = password,
            hintText = hint,
            enabled = enabled,
            visible = visible,
            children = children,
        )
    }

    private fun generateNodeId(
        resourceId: String?,
        className: String?,
        bounds: BoundsData,
        depth: Int,
        index: Int,
        parentId: String,
    ): String {
        val input =
            "${resourceId.orEmpty()}|${className.orEmpty()}|${bounds.left},${bounds.top}," +
                "${bounds.right},${bounds.bottom}|$depth|$index|$parentId"
        return "root_${input.hashCode().toUInt().toString(16)}"
    }

    private fun XmlPullParser.booleanAttribute(
        name: String,
        default: Boolean = false,
    ): Boolean = getAttributeValue(null, name)?.toBooleanStrictOrNull() ?: default

    private fun skipCurrentTag(parser: XmlPullParser) {
        val startDepth = parser.depth
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.END_TAG && parser.depth == startDepth) return
        }
    }

    private companion object {
        const val NODE_TAG = "node"
        const val ATTR_CLASS = "class"
        const val ATTR_PACKAGE = "package"
        const val ATTR_TEXT = "text"
        const val ATTR_CONTENT_DESC = "content-desc"
        const val ATTR_RESOURCE_ID = "resource-id"
        const val ATTR_BOUNDS = "bounds"
        const val ATTR_CLICKABLE = "clickable"
        const val ATTR_LONG_CLICKABLE = "long-clickable"
        const val ATTR_FOCUSABLE = "focusable"
        const val ATTR_SCROLLABLE = "scrollable"
        const val ATTR_EDITABLE = "editable"
        const val ATTR_PASSWORD = "password"
        const val ATTR_ENABLED = "enabled"
        const val ATTR_DISPLAYED = "displayed"
        const val ATTR_HINT = "hint"
    }
}

private val ROOT_UI_BOUNDS_PATTERN = Regex("\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]")

/**
 * Parses Android UiAutomator's [left,top][right,bottom] screen bounds.
 *
 * Missing/malformed geometry is rejected instead of inventing a zero-sized rectangle: the caller may
 * use these bounds for privacy masking, where a silent fallback could leak screenshot content.
 */
internal fun parseRootUiHierarchyBounds(value: String?): BoundsData {
    val match =
        value?.let(ROOT_UI_BOUNDS_PATTERN::matchEntire)
            ?: throw IllegalArgumentException("UI hierarchy node is missing valid screen bounds")
    val (left, top, right, bottom) = match.destructured
    val bounds =
        BoundsData(
            left = left.toIntOrNull() ?: throw IllegalArgumentException("UI node left bound is invalid"),
            top = top.toIntOrNull() ?: throw IllegalArgumentException("UI node top bound is invalid"),
            right = right.toIntOrNull() ?: throw IllegalArgumentException("UI node right bound is invalid"),
            bottom = bottom.toIntOrNull() ?: throw IllegalArgumentException("UI node bottom bound is invalid"),
        )
    require(bounds.right >= bounds.left && bounds.bottom >= bounds.top) {
        "UI hierarchy node has inverted screen bounds"
    }
    return bounds
}
