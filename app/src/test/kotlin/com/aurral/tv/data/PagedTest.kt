package com.aurral.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagedTest {
    /** A Library of [size] numbered songs, newest first, ten to a page. */
    private class Songs(var size: Int) {
        var failures = 0
        var gate: CompletableDeferred<Unit>? = null
        val list = Paged<Int>(keyOf = { it }, retryMs = 1) { page ->
            val now = size
            gate?.await()
            if (failures > 0) { failures--; error("no answer") }
            val all = (now downTo 1).toList()
            PageResult(all.drop((page - 1) * 10).take(10), hasMore = page * 10 < now, total = now)
        }
    }

    @Test fun `a list read far down keeps its length when songs come in`() {
        val songs = Songs(200)
        runBlocking { songs.list.loadMore(this, pages = 15) }
        assertEquals(150, songs.list.items.size)
        songs.size = 201
        runBlocking { songs.list.reload(this) }
        assertEquals((201 downTo 52).toList(), songs.list.items.toList())
        runBlocking { songs.list.loadMore(this) }
        assertEquals((201 downTo 42).toList(), songs.list.items.toList())
    }

    @Test fun `a change during a read is read too`() {
        val songs = Songs(5)
        runBlocking { songs.list.loadMore(this) }
        val gate = CompletableDeferred<Unit>().also { songs.gate = it }
        songs.size = 6
        runBlocking {
            songs.list.reload(this)
            yield()
            songs.size = 7
            songs.list.reload(this)
            songs.gate = null
            gate.complete(Unit)
        }
        assertEquals((7 downTo 1).toList(), songs.list.items.toList())
        assertFalse(songs.list.stale)
    }

    @Test fun `a failed read is tried again, and keeps the list meanwhile`() {
        val songs = Songs(5)
        runBlocking { songs.list.loadMore(this) }
        songs.size = 6
        songs.failures = 2
        runBlocking { songs.list.reload(this) }
        assertEquals((6 downTo 1).toList(), songs.list.items.toList())
        songs.size = 7
        songs.failures = 99
        runBlocking { songs.list.reload(this) }
        assertEquals("gave up after three tries", 96, songs.failures)
        assertEquals((6 downTo 1).toList(), songs.list.items.toList())
        assertTrue(songs.list.stale)
        assertFalse(songs.list.loading)
    }

    @Test fun `a list that got shorter ends where it should`() {
        val songs = Songs(35)
        runBlocking { songs.list.loadMore(this, pages = 4) }
        songs.size = 12
        runBlocking { songs.list.reload(this) }
        assertEquals((12 downTo 1).toList(), songs.list.items.toList())
        assertFalse(songs.list.hasMore)
    }
}
