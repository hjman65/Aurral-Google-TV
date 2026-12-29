package com.aurral.tv.data

import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ProblemLogTest {
    private val prefs = MemoryPrefs()
    private var now = 1_000L
    private val log = ProblemLog(prefs) { now }

    @Test fun `the newest is first, and they're still there when the app opens again`() {
        log.add("Skipped it.", "Song 1", user = 1)
        now += 1_000
        log.add("Skipped it.", "Song 2", user = 1)
        assertEquals(listOf("Song 2", "Song 1"), ProblemLog(prefs).all.value.map { it.song })
    }

    @Test fun `the same again is counted, unless it's much later`() {
        repeat(3) { log.add("Lost the connection.", null, user = 1); now += 60_000 }
        assertEquals(listOf(3), log.all.value.map { it.times })
        now += 3_600_000
        log.add("Lost the connection.", null, user = 1)
        assertEquals(listOf(1, 3), log.all.value.map { it.times })
    }

    @Test fun `only the last ones are kept`() {
        repeat(ProblemLog.MOST + 5) { log.add("Skipped it.", "Song $it", user = 1) }
        assertEquals(ProblemLog.MOST, log.all.value.size)
        assertEquals("Song ${ProblemLog.MOST + 4}", log.all.value.first().song)
    }

    @Test fun `clearing leaves what other users had`() {
        log.add("Skipped it.", "Ana's song", user = 1)
        log.add("Skipped it.", "Ben's song", user = 2)
        log.clear(user = 1)
        assertEquals(listOf("Ben's song"), log.all.value.map { it.song })
    }

    @Test fun `the same id on another server is somebody else`() {
        val here = Session("http://one", token = "a", user = User(1, "ana"))
        assertEquals(ProblemLog.ownerOf(here), ProblemLog.ownerOf(here.copy(token = "b")))
        assertNotEquals(ProblemLog.ownerOf(here), ProblemLog.ownerOf(here.copy(serverUrl = "http://two")))
    }
}
