package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSpaceTest {
    // A TV's screen is 540 dp tall, and a field 58.
    private fun shift(top: Float, keyboard: Float = 0f) = KeyboardSpace.shift(top, top + 58, 540f, keyboard, 16f)

    @Test fun `a field in the middle moves above the keyboard`() {
        assertEquals(216f, 257 + 58 + shift(257f), 0.01f)
    }

    @Test fun `a field at the top stays put`() {
        assertEquals(0f, shift(28f), 0.01f)
    }

    @Test fun `a taller keyboard moves it further`() {
        assertEquals(540f - 380 - 16, 257 + 58 + shift(257f, keyboard = 380f), 0.01f)
    }

    @Test fun `a keyboard over the whole screen doesn't push the field off it`() {
        assertEquals(16f, 257 + shift(257f, keyboard = 540f), 0.01f)
        assertEquals(0f, shift(10f, keyboard = 540f), 0.01f)
    }
}
