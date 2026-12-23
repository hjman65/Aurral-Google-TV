package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FadeTest {
    @Test fun `a fade takes at most a quarter of the shorter song`() {
        assertEquals(6_000L, fadeLengthMs(6, 200_000, 180_000))
        assertEquals(5_000L, fadeLengthMs(12, 200_000, 20_000))
        assertEquals(6_000L, fadeLengthMs(6, 200_000, null))
        assertNull(fadeLengthMs(6, 200_000, 3_000))
    }

    @Test fun `loudness stays even through a fade`() {
        for (i in 0..10) {
            val at = i / 10f
            assertEquals(1f, fadeIn(at) * fadeIn(at) + fadeOut(at) * fadeOut(at), 0.001f)
        }
        assertEquals(0f, fadeOut(3f), 0.001f)
        assertEquals(1f, fadeIn(3f), 0.001f)
    }

    @Test fun `songs of one album flow into each other`() {
        val song = Track("a", "A", "X", album = "One", libraryAlbumId = "1")
        assertTrue(song.flowsInto(song.copy(key = "b")))
        assertFalse(song.flowsInto(song.copy(libraryAlbumId = "2")))
        assertTrue(song.copy(libraryAlbumId = null).flowsInto(song))
        assertFalse(Track("a", "A", "X").flowsInto(Track("b", "B", "X")))
    }
}
