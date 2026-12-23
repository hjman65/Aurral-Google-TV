package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropTest {
    @Test fun `any color behind the app leaves its text and highlights as readable as on its surfaces`() {
        for (light in listOf(false, true)) for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            val chosen = (r shl 16) or (g shl 8) or b
            val behind = behindText(chosen, light)
            val text = if (light) 0x111111 else 0xFFFFFF
            val surface = if (light) LIGHT_SURFACE_HIGH else DARK_SURFACE_HIGH
            assertTrue(colorCode(chosen), contrast(text, behind) >= contrast(text, surface) - 0.001)
            assertTrue(colorCode(chosen), contrast(accentOf(chosen, light).main, behind) >= 3.0)
        }
    }

    @Test fun `a color already far enough from the text is left alone`() {
        assertEquals(0x0A0A0A, behindText(0x0A0A0A, light = false))
        assertEquals(0xF8F8F8, behindText(0xF8F8F8, light = true))
    }

    @Test fun `hue survives`() {
        val red = behindText(0xFF0000, light = false)
        assertTrue(red shr 16 > 0x40)
        assertEquals(0, red and 0xFFFF)
    }

    @Test fun `a cover of one color stays that color, and opaque`() {
        val soft = softBackdrop(IntArray(24 * 16) { 0xFF101820.toInt() }, 24, 16, light = false)
        assertTrue(soft.all { it == 0xFF101820.toInt() })
    }

    @Test fun `hard edges are gone`() {
        // Black beside dark gray: next to each other, no two pixels differ by much.
        val soft = softBackdrop(IntArray(64 * 64) { if (it % 64 < 32) 0xFF000000.toInt() else 0xFF202020.toInt() }, 64, 64, light = false)
        for (y in 0 until 64) for (x in 1 until 64) assertTrue((soft[y * 64 + x] and 0xFF) - (soft[y * 64 + x - 1] and 0xFF) <= 3)
        assertTrue(soft[0] and 0xFF < 4 && soft[63] and 0xFF > 28)
    }
}
