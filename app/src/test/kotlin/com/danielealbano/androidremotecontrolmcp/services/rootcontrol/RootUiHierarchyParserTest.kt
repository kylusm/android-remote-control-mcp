package com.danielealbano.androidremotecontrolmcp.services.rootcontrol

import com.danielealbano.androidremotecontrolmcp.services.accessibility.BoundsData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class RootUiHierarchyParserTest {
    @Test
    fun `parses normal screen bounds`() {
        assertEquals(
            BoundsData(left = 12, top = 34, right = 560, bottom = 780),
            parseRootUiHierarchyBounds("[12,34][560,780]"),
        )
    }

    @Test
    fun `preserves negative bounds for partially offscreen nodes`() {
        assertEquals(
            BoundsData(left = -24, top = -8, right = 180, bottom = 96),
            parseRootUiHierarchyBounds("[-24,-8][180,96]"),
        )
    }

    @Test
    fun `rejects missing and malformed bounds rather than creating an empty rectangle`() {
        assertThrows(IllegalArgumentException::class.java) {
            parseRootUiHierarchyBounds(null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseRootUiHierarchyBounds("0,0,100,100")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseRootUiHierarchyBounds("[x,0][100,100]")
        }
    }

    @Test
    fun `rejects inverted bounds`() {
        assertThrows(IllegalArgumentException::class.java) {
            parseRootUiHierarchyBounds("[100,0][50,100]")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseRootUiHierarchyBounds("[0,100][50,50]")
        }
    }
}
