package com.aurral.tv.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayOutboxTest {
    private var saved: String? = null
    private fun outbox(now: Long = 1_000) = PlayOutbox(saved, { saved = it }, { now })
    private fun play(id: String, at: Long = 1_000, user: Long = 1) = HeldPlay(Track("lib:$id", id, "artist"), at, "http://tv", user)
    private val down = ApiException(0, "down")

    @Test fun `plays outlive the app and go oldest first`() = runTest {
        outbox().apply { add(play("a")); add(play("b")); flush { throw down } }
        val sent = mutableListOf<String>()
        outbox().flush { sent += it.track.title; true }
        assertEquals(listOf("a", "b"), sent)
        assertEquals(0, outbox().size)
    }

    @Test fun `one user's trouble doesn't hold up another's plays`() = runTest {
        val box = outbox().apply { add(play("a", user = 1)); add(play("b", user = 1)); add(play("c", user = 2)) }
        val tried = mutableListOf<String>()
        box.flush { tried += it.track.title; it.userId == 2L }
        assertEquals(listOf("a", "c"), tried)
        assertEquals(2, box.size)
    }

    @Test fun `a refused play is dropped, and an old one`() = runTest {
        val box = outbox().apply { add(play("bad")); add(play("good")) }
        val sent = mutableListOf<String>()
        box.flush { if (it.track.title == "bad") throw ApiException(400, "no") else { sent += it.track.title; true } }
        assertEquals(listOf("good"), sent)
        box.add(play("old"))
        assertEquals(0, outbox(now = 40L * 24 * 3600 * 1000).size)
    }

    @Test fun `unreadable storage starts empty`() {
        saved = "nonsense"
        assertEquals(0, outbox().size)
    }
}
