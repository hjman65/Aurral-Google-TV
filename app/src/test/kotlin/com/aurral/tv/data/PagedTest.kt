package com.aurral.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    /** A Library of [size] numbered albums in order, ten to a page, that counts what is asked of it. */
    private class Albums(var size: Int = 4_000) {
        var pages = 0
        var peeks = 0
        var failing = false
        var gate: CompletableDeferred<Unit>? = null
        val list: Paged<Int> = Paged(keyOf = { it }, retryMs = 1, pageSize = 10, peek = { index ->
            peeks++
            if (failing) error("no answer")
            index.takeIf { it < size }
        }) { page ->
            pages++
            gate?.await()
            if (failing) error("no answer")
            PageResult((0 until size).drop((page - 1) * 10).take(10), hasMore = page * 10 < size, total = size)
        }

        fun prepare(target: Int) = runBlocking {
            list.prepare(this) { items -> items.indexOfFirst { it >= target }.takeIf { it >= 0 } }
        }

        /** Jumps to the first album numbered [target] or more, and gives the album landed on. */
        fun jump(target: Int): Int? = runBlocking {
            list.find(this) { items -> items.indexOfFirst { it >= target }.takeIf { it >= 0 } }
        }?.let { list.items[it] }
    }

    @Test fun `a jump far down reads only the pages around it`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.pages = 0
        assertEquals(3_777, albums.jump(3_777))
        assertTrue("${albums.pages} pages", albums.pages <= 6)
        // Two rounds for 400 pages.
        assertTrue("${albums.peeks} looks", albums.peeks <= 24)
        assertFalse(albums.list.atStart)
        assertEquals("each album knows its place", albums.list.items.first(), albums.list.first)
    }

    @Test fun `a letter paused on is there with nothing more to read`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        runBlocking { albums.list.survey(this) }
        assertEquals("only looks", 1, albums.pages)
        assertTrue("${albums.peeks} looks", albums.peeks in 1..16)
        albums.prepare(3_777)
        assertEquals("the list on screen stays", (0..9).toList(), albums.list.items.toList())
        val (pages, peeks) = albums.pages to albums.peeks
        assertTrue("$pages pages", pages <= 7)
        assertEquals(3_777, albums.jump(3_777))
        assertEquals(pages to peeks, albums.pages to albums.peeks)
    }

    @Test fun `a jump doesn't wait for more of the part it leaves`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.prepare(3_000)
        albums.gate = CompletableDeferred()
        runBlocking {
            albums.list.loadMore(this)
            yield()
            assertTrue(albums.list.loading)
            assertEquals(3_000, withTimeout(5_000) { albums.list.find(this) { items -> items.indexOfFirst { it >= 3_000 }.takeIf { it >= 0 } } }?.let { albums.list.items[it] })
        }
        assertFalse(albums.list.loading)
        assertEquals(albums.list.items.first(), albums.list.first)
    }

    @Test fun `a jump gets there while the screen keeps asking for more`() {
        val albums = Albums()
        runBlocking {
            albums.list.loadMore(this)
            // As the screen does: more is asked for the moment nothing is being read, whoever's turn it is.
            val asking = List(5) {
                launch {
                    while (true) {
                        if (!albums.list.loading) albums.list.loadMore(this@runBlocking)
                        yield()
                    }
                }
            }
            for (target in listOf(3_000, 500, 3_900)) {
                val index = withTimeout(5_000) { albums.list.find(this@runBlocking) { items -> items.indexOfFirst { it >= target }.takeIf { it >= 0 } } }
                assertEquals(target, albums.list.items[index!!])
                assertEquals(albums.list.items.first(), albums.list.first)
            }
            asking.forEach { it.cancel() }
        }
        assertFalse(albums.list.loading)
    }

    @Test fun `a jump given up leaves the list working`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.gate = CompletableDeferred()
        runBlocking {
            val jump = launch { albums.list.find(this@runBlocking) { items -> items.indexOfFirst { it >= 3_000 }.takeIf { it >= 0 } } }
            repeat(20) { yield() }
            jump.cancelAndJoin()
            albums.gate!!.complete(Unit)
        }
        assertFalse(albums.list.loading)
        assertEquals((0..9).toList(), albums.list.items.toList())
        runBlocking { albums.list.loadMore(this) }
        assertEquals((0..19).toList(), albums.list.items.toList())
    }

    @Test fun `what was read for a jump isn't used once the Library has changed`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.prepare(3_000)
        albums.size = 2_000
        runBlocking { albums.list.reload(this) }
        assertEquals(1_999, albums.jump(3_000))
    }

    @Test fun `every place can be jumped to, from anywhere`() {
        for (size in listOf(1, 9, 10, 11, 95, 1_003)) {
            val albums = Albums(size)
            runBlocking { albums.list.loadMore(this) }
            for (target in (0 until size step 7) + listOf(size - 1, 0, size / 2, 10, 9)) {
                val there = target.coerceIn(0, size - 1)
                assertEquals("$there of $size", there, albums.jump(there))
                assertEquals(albums.list.items.first(), albums.list.first)
                assertEquals("no gaps", (albums.list.items.first()..albums.list.items.last()).toList(), albums.list.items.toList())
            }
        }
    }

    @Test fun `a jump past the last goes to the end`() {
        val albums = Albums(305)
        runBlocking { albums.list.loadMore(this) }
        assertEquals(304, albums.jump(9_999))
        assertFalse(albums.list.hasMore)
    }

    @Test fun `a jump close by keeps what is loaded`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this, pages = 3) }
        assertEquals(42, albums.jump(42))
        assertTrue(albums.list.atStart)
        assertEquals((0..albums.list.items.last()).toList(), albums.list.items.toList())
        assertTrue("${albums.pages} pages", albums.pages <= 9)
    }

    @Test fun `scrolling back up reads the pages before, to the very start`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.jump(500)
        while (!albums.list.atStart) {
            val before = albums.list.pagesWantedBefore(firstVisible = 0, most = 30)
            assertTrue(before in 1..3)
            runBlocking { albums.list.loadBefore(this, before) }
            assertEquals(albums.list.items.first(), albums.list.first)
        }
        assertEquals(0, albums.list.first)
        assertEquals((0..albums.list.items.last()).toList(), albums.list.items.toList())
        assertEquals(0, albums.list.pagesWantedBefore(firstVisible = 0, most = 30))
    }

    @Test fun `an album's place holds when others were read in before it since it was drawn`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.jump(500)
        val index = albums.list.items.indexOf(500)
        assertEquals(500, albums.list.placeOf(500, index))
        runBlocking { albums.list.loadBefore(this, 3) }
        assertEquals(500, albums.list.placeOf(500, index))
        // Not one of the albums, as the count above the songs.
        assertEquals(albums.list.first, albums.list.placeOf("count", 0))
    }

    @Test fun `a jump that can't be read leaves the list as it was`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.failing = true
        assertEquals(null, albums.jump(3_000))
        assertEquals((0..9).toList(), albums.list.items.toList())
        assertFalse(albums.list.loading)
        albums.failing = false
        assertEquals(3_000, albums.jump(3_000))
    }

    @Test fun `a change in the Library reads the same part again`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.jump(3_000)
        val before = albums.list.items.toList()
        runBlocking { albums.list.reload(this) }
        assertEquals(before, albums.list.items.toList())
        // Most of the Library went away, and this part with it.
        albums.size = 25
        runBlocking { albums.list.reload(this) }
        assertTrue(albums.list.atStart)
        assertEquals((0..9).toList(), albums.list.items.toList())
        assertEquals(0, albums.list.first)
    }

    @Test fun `opened anew, it starts at the top`() {
        val albums = Albums()
        runBlocking { albums.list.loadMore(this) }
        albums.jump(3_000)
        runBlocking { albums.list.restart(this) }
        assertTrue(albums.list.atStart)
        assertEquals((0..9).toList(), albums.list.items.toList())
    }

    @Test fun `enough is loaded ahead, but nothing past the end`() {
        val albums = Albums(45)
        runBlocking { albums.list.loadMore(this) }
        assertEquals(4, albums.list.pagesWantedAfter(lastVisible = 5))
        runBlocking { albums.list.loadMore(this, pages = 4) }
        assertEquals("five pages in all", 5, albums.pages)
        assertEquals(0, albums.list.pagesWantedAfter(lastVisible = 44))
        assertEquals((0..44).toList(), albums.list.items.toList())
    }
}
