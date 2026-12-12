package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class RootControlWireProtocolTest {
    @Test
    fun `encodes a normalized tap as a typed request`() {
        val request = RootControlWireProtocol.actionRequest(RootInputAction.Tap(0.25, 0.75))
        val input = DataInputStream(ByteArrayInputStream(request))

        assertEquals(RootControlWireProtocol.VERSION, input.readUnsignedByte())
        assertEquals(RootControlWireProtocol.Operation.TAP.code, input.readUnsignedByte())
        assertEquals(0.25, input.readDouble())
        assertEquals(0.75, input.readDouble())
        assertEquals(0, input.available())
    }

    @Test
    fun `encodes text as length-prefixed UTF-8 rather than a command string`() {
        val text = "Hello 世界"
        val request = RootControlWireProtocol.actionRequest(RootInputAction.TypeText(text))
        val input = DataInputStream(ByteArrayInputStream(request))

        input.readUnsignedByte()
        assertEquals(RootControlWireProtocol.Operation.TYPE_TEXT.code, input.readUnsignedByte())
        val size = input.readInt()
        val encoded = ByteArray(size)
        input.readFully(encoded)

        assertArrayEquals(text.toByteArray(Charsets.UTF_8), encoded)
        assertEquals(0, input.available())
    }

    @Test
    fun `frames are length prefixed and round trip exactly`() {
        val body = RootControlWireProtocol.actionRequest(RootInputAction.PressKey(4))
        val framed = ByteArrayOutputStream()

        RootControlWireProtocol.writeFrame(framed, body)

        val input = DataInputStream(ByteArrayInputStream(framed.toByteArray()))
        assertEquals(body.size, input.readInt())
        val read = RootControlWireProtocol.readFrame(input)

        assertArrayEquals(body, read)
    }

    @Test
    fun `rejects unknown operation codes and unsupported protocol versions`() {
        assertThrows(IllegalArgumentException::class.java) {
            RootControlWireProtocol.decodeOperation(byteArrayOf(RootControlWireProtocol.VERSION.toByte(), 99))
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootControlWireProtocol.decodeOperation(byteArrayOf(99, RootControlWireProtocol.Operation.HELLO.code.toByte()))
        }
    }

    @Test
    fun `rejects invalid frame lengths before reading payload`() {
        val tooLargeHeader = ByteArrayOutputStream().also {
            DataOutputStream(it).writeInt(RootControlWireProtocol.MAX_FRAME_BYTES + 1)
        }

        assertThrows(IllegalArgumentException::class.java) {
            RootControlWireProtocol.readFrame(ByteArrayInputStream(tooLargeHeader.toByteArray()))
        }
    }
}
