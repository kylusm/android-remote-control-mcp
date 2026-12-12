package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("RootControlBackend contract")
class RootControlBackendTest {
    @Test
    fun `accepts normalized screen coordinates at boundaries`() {
        val action = RootInputAction.Tap(x = 0.0, y = 1.0)

        assertEquals(0.0, action.x)
        assertEquals(1.0, action.y)
    }

    @Test
    fun `rejects coordinates outside the logical display`() {
        assertThrows(IllegalArgumentException::class.java) {
            RootInputAction.Tap(x = 1.01, y = 0.5)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootInputAction.Tap(x = Double.NaN, y = 0.5)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootInputAction.Swipe(
                fromX = 0.5,
                fromY = 0.5,
                toX = 0.5,
                toY = -0.1,
                durationMs = 300,
            )
        }
    }

    @Test
    fun `rejects unsafe input durations and empty text`() {
        assertThrows(IllegalArgumentException::class.java) {
            RootInputAction.LongPress(x = 0.5, y = 0.5, durationMs = 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootInputAction.Swipe(
                fromX = 0.1,
                fromY = 0.1,
                toX = 0.9,
                toY = 0.9,
                durationMs = 0,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootInputAction.TypeText("")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootInputAction.TypeText("bad\u0000text")
        }
    }

    @Test
    fun `validates screen frame metadata`() {
        assertThrows(IllegalArgumentException::class.java) {
            RootScreenFrame(
                image = byteArrayOf(1),
                mimeType = "image/jpeg",
                width = 0,
                height = 100,
                rotation = 0,
                capturedAtElapsedRealtimeMs = 10,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootScreenFrame(
                image = byteArrayOf(1),
                mimeType = "text/plain",
                width = 100,
                height = 100,
                rotation = 0,
                capturedAtElapsedRealtimeMs = 10,
            )
        }
    }

    @Test
    fun `batch summary reports only complete successful sequences as succeeded`() {
        val successful =
            RootControlBatchResult(
                steps = listOf(
                    RootControlStepResult(0, true, 10, true),
                    RootControlStepResult(1, true, 12, false),
                ),
                stoppedAfterFailure = false,
            )
        val failed =
            RootControlBatchResult(
                steps = listOf(
                    RootControlStepResult(0, true, 10, true),
                    RootControlStepResult(1, false, 12, null, "input injection failed"),
                ),
                stoppedAfterFailure = true,
            )
        val empty =
            RootControlBatchResult(
                emptyList(),
                stoppedAfterFailure = false,
            )

        assertTrue(successful.succeeded)
        assertFalse(failed.succeeded)
        assertFalse(empty.succeeded)
    }
}
