package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * Length-prefixed binary protocol shared by the Android app and the KernelSU root-control agent.
 *
 * Frames are intentionally typed and bounded. No request carries a shell command, executable path,
 * environment variable, or arbitrary file operation.
 *
 * Frame body:
 * - 1 byte protocol version
 * - 1 byte operation code
 * - operation-specific fixed-width fields / length-prefixed UTF-8 strings
 *
 * All integers and doubles use Java Data{Input,Output}Stream big-endian encoding.
 */
internal object RootControlWireProtocol {
    const val VERSION = 1
    const val MAX_FRAME_BYTES = 32 * 1024 * 1024
    const val MAX_TEXT_BYTES = 64 * 1024

    internal enum class Operation(
        val code: Int,
    ) {
        HELLO(1),
        CAPTURE_SCREEN(2),
        CAPTURE_UI_HIERARCHY(3),
        TAP(16),
        LONG_PRESS(17),
        SWIPE(18),
        TYPE_TEXT(19),
        PRESS_KEY(20),
        BACK(21),
        HOME(22),
        RECENTS(23),
        SHUTDOWN(127),
        ;

        companion object {
            fun fromCode(code: Int): Operation? = entries.firstOrNull { it.code == code }
        }
    }

    fun helloRequest(): ByteArray = request(Operation.HELLO)

    fun captureScreenRequest(): ByteArray = request(Operation.CAPTURE_SCREEN)

    fun captureUiHierarchyRequest(): ByteArray = request(Operation.CAPTURE_UI_HIERARCHY)

    fun shutdownRequest(): ByteArray = request(Operation.SHUTDOWN)

    fun actionRequest(action: RootInputAction): ByteArray =
        when (action) {
            is RootInputAction.Tap -> {
                request(Operation.TAP) {
                    writeDouble(action.x)
                    writeDouble(action.y)
                }
            }

            is RootInputAction.LongPress -> {
                request(Operation.LONG_PRESS) {
                    writeDouble(action.x)
                    writeDouble(action.y)
                    writeLong(action.durationMs)
                }
            }

            is RootInputAction.Swipe -> {
                request(Operation.SWIPE) {
                    writeDouble(action.fromX)
                    writeDouble(action.fromY)
                    writeDouble(action.toX)
                    writeDouble(action.toY)
                    writeLong(action.durationMs)
                }
            }

            is RootInputAction.TypeText -> {
                request(Operation.TYPE_TEXT) {
                    writeUtf8(action.text, MAX_TEXT_BYTES)
                }
            }

            is RootInputAction.PressKey -> {
                request(Operation.PRESS_KEY) {
                    writeInt(action.keyCode)
                }
            }

            RootInputAction.Back -> {
                request(Operation.BACK)
            }

            RootInputAction.Home -> {
                request(Operation.HOME)
            }

            RootInputAction.Recents -> {
                request(Operation.RECENTS)
            }
        }

    /** Writes one complete length-prefixed frame. */
    fun writeFrame(
        output: OutputStream,
        body: ByteArray,
    ) {
        require(body.isNotEmpty()) { "Frame body must not be empty" }
        require(body.size <= MAX_FRAME_BYTES) { "Frame exceeds $MAX_FRAME_BYTES bytes" }
        DataOutputStream(output).apply {
            writeInt(body.size)
            write(body)
            flush()
        }
    }

    /** Reads one complete frame, rejecting invalid or oversized lengths before allocation. */
    fun readFrame(input: InputStream): ByteArray {
        val data = DataInputStream(input)
        val size =
            try {
                data.readInt()
            } catch (e: EOFException) {
                throw e
            }
        require(size in 1..MAX_FRAME_BYTES) { "Invalid root-agent frame length: $size" }
        return ByteArray(size).also { frame ->
            data.readFully(frame)
        }
    }

    internal fun decodeResponse(
        body: ByteArray,
        expectedOperation: Operation,
    ): DataInputStream {
        require(body.size >= HEADER_BYTES + RESPONSE_STATUS_BYTES) { "Root-agent response header is truncated" }
        val input = DataInputStream(ByteArrayInputStream(body))
        val version = input.readUnsignedByte()
        require(version == VERSION) { "Unsupported root-agent protocol version: $version" }
        val status = input.readUnsignedByte()
        val operationCode = input.readUnsignedByte()
        require(operationCode == expectedOperation.code) { "Root-agent response operation does not match request" }
        if (status == RESPONSE_ERROR) {
            val message = readUtf8(input, MAX_ERROR_BYTES)
            throw RootControlAgentException(message)
        }
        require(status == RESPONSE_SUCCESS) { "Unknown root-agent response status: $status" }
        return input
    }

    internal fun decodeOperation(body: ByteArray): Operation {
        require(body.size >= HEADER_BYTES) { "Root-agent frame header is truncated" }
        val input = DataInputStream(ByteArrayInputStream(body))
        val version = input.readUnsignedByte()
        require(version == VERSION) { "Unsupported root-agent protocol version: $version" }
        val code = input.readUnsignedByte()
        return Operation.fromCode(code) ?: throw IllegalArgumentException("Unknown root-agent operation: $code")
    }

    private fun request(
        operation: Operation,
        payload: DataOutputStream.() -> Unit = {},
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeByte(VERSION)
            writeByte(operation.code)
            payload()
            flush()
        }
        return bytes.toByteArray().also {
            require(it.size <= MAX_FRAME_BYTES) { "Request exceeds $MAX_FRAME_BYTES bytes" }
        }
    }

    internal fun readUtf8(
        input: DataInputStream,
        maxBytes: Int,
    ): String {
        val size = input.readInt()
        require(size in 1..maxBytes) { "Invalid UTF-8 field length: $size" }
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    internal fun requireNoTrailingBytes(input: DataInputStream) {
        require(input.available() == 0) { "Unexpected trailing root-agent response data" }
    }

    private fun DataOutputStream.writeUtf8(
        value: String,
        maxBytes: Int,
    ) {
        val encoded = value.toByteArray(Charsets.UTF_8)
        require(encoded.size <= maxBytes) { "UTF-8 value exceeds $maxBytes bytes" }
        writeInt(encoded.size)
        write(encoded)
    }

    private const val HEADER_BYTES = 2
    private const val RESPONSE_STATUS_BYTES = 1
    private const val RESPONSE_SUCCESS = 0
    private const val RESPONSE_ERROR = 1
    private const val MAX_ERROR_BYTES = 2048
}

internal class RootControlAgentException(
    message: String,
) : Exception(message)
