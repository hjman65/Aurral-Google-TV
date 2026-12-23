package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentTest {
    @Test fun `Aurral's green is drawn as it always was`() {
        assertEquals(Accent(main = 0x84CC16, strong = 0xA3E635, on = 0x000000), accentOf(AURRAL_GREEN))
    }

    @Test fun `any colour stands out from the background and carries readable text`() {
        for (light in listOf(false, true)) for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            val chosen = (r shl 16) or (g shl 8) or b
            val accent = accentOf(chosen, light)
            val surface = if (light) LIGHT_SURFACE_HIGH else DARK_SURFACE_HIGH
            assertTrue(colorCode(chosen), contrast(accent.main, surface) >= 3.0)
            assertTrue(colorCode(chosen), contrast(accent.on, accent.main) >= 4.5)
            assertTrue(colorCode(chosen), contrast(accent.strong, surface) >= 3.0)
        }
    }

    @Test fun `a colour that already shows is left alone`() {
        listOf(0x3B82F6, 0xEF4444, 0xFFFFFF, 0xFACC15).forEach { assertEquals(it, accentOf(it).main) }
    }

    @Test fun `white becomes near-black in light mode`() {
        assertEquals(Accent(main = 0x171717, strong = 0x101010, on = 0xFFFFFF), accentOf(0xFFFFFF, light = true))
    }

    @Test fun `colour codes are read with or without the hash, long or short`() {
        assertEquals(0x1E90FF, parseColorCode("#1E90FF"))
        assertEquals(0x1E90FF, parseColorCode(" 1e90ff "))
        assertEquals(0x1199FF, parseColorCode("#19f"))
        listOf("", "#", "12345", "#1234567", "green", "-12345", "+1e90f").forEach { assertNull(it, parseColorCode(it)) }
        assertEquals("#00000A", colorCode(10))
    }

    @Test fun `sliders reach the plain colours and read them back`() {
        mapOf(
            SliderColor(0, 100, 100) to 0xFF0000,
            SliderColor(60, 100, 100) to 0xFFFF00,
            SliderColor(120, 100, 100) to 0x00FF00,
            SliderColor(180, 100, 100) to 0x00FFFF,
            SliderColor(240, 100, 100) to 0x0000FF,
            SliderColor(300, 100, 100) to 0xFF00FF,
            SliderColor(0, 0, 100) to 0xFFFFFF,
            SliderColor(0, 0, 0) to 0x000000,
        ).forEach { (slider, rgb) ->
            assertEquals(rgb, slider.toRgb())
            assertEquals(slider, SliderColor.of(rgb))
        }
    }

    @Test fun `sliders come close to any colour`() {
        for (r in 0..255 step 15) for (g in 0..255 step 15) for (b in 0..255 step 15) {
            val rgb = (r shl 16) or (g shl 8) or b
            val near = SliderColor.of(rgb).toRgb()
            listOf(16, 8, 0).forEach { shift ->
                assertTrue(colorCode(rgb), kotlin.math.abs((rgb shr shift and 0xFF) - (near shr shift and 0xFF)) <= 5)
            }
        }
    }
}
