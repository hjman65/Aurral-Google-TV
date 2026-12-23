package com.aurral.tv.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class PlayerConnectTest {
    private val song = Track(
        key = "lib:42", title = "Song", artist = "Artist", album = "Album",
        streamPath = "/library/stream/7/42", artworkUrl = "/api/library/albums/7/cover", durationMs = 200_000, format = "flac",
        libraryTrackId = "42", libraryAlbumId = "7", favoriteId = "song:mbid:x",
    )

    private fun state(current: ConnectTrack?) = ConnectState(
        revision = 1, windowStart = 0, currentIndex = if (current == null) -1 else 0, currentTrack = current,
        isPlaying = false, isStarting = false, isLoading = false, position = 0.0, duration = 0.0,
        isShuffleEnabled = false, repeatMode = "off", autoplayEnabled = true, playbackError = null,
    )

    private fun parse(text: String) = AurralJson.parseToJsonElement(text).jsonObject

    @Test fun `a song survives the trip to another player and back`() {
        val sent = song.toConnect("e1")
        assertEquals("/api/library/stream/7/42", sent.src)
        assertEquals("42", sent.id)
        assertEquals(song, sent.toTrack())
        val flow = song.copy(key = "job:9", streamPath = "/playlists/stream/9", reportPlays = false)
        assertEquals(flow, flow.toConnect("e2").toTrack())
        val clip = Track(key = "clip:5", title = "Clip", artist = "A", previewUrl = "/api/deezer/preview?artist=A&title=Wait...", reportPlays = false)
        assertEquals(clip, clip.toConnect("e3").toTrack())
    }

    @Test fun `another player's stream keeps neither its token nor its quality`() {
        val track = ConnectTrack(id = "1", src = "/api/library/stream/7/42?token=secret&format=mp3&maxBitRate=128").toTrack()
        assertEquals("/library/stream/7/42", track?.streamPath)
    }

    @Test fun `only this server's paths play`() {
        for (src in listOf("https://evil.example/a.mp3", "//evil.example/a.mp3", "", "/api/../secret", "\\\\evil")) {
            assertNull(src, ConnectTrack(id = "1", src = src).toTrack())
        }
    }

    @Test fun `commands are read with ids as numbers or text`() {
        val message = parse(
            """{"channel":"player-connect","timestamp":1,"type":"player_command","requestId":"r1","fromClientId":"c1","command":
            {"type":"play_queue","startTrackId":42,"source":{"type":"album","id":7},"tracks":[{"entryId":"in:1","id":42,"title":"T","artist":"A",
            "album":"B","src":"/api/library/stream/7/42","artwork":null,"durationMs":1234.5,"libraryTrackId":42}]}}""",
        )
        val command = ConnectMessages.read(message) as ConnectMessage.Command
        assertEquals("play_queue", command.command.type)
        assertEquals("42", command.command.startTrackId)
        assertEquals(1234L, command.command.tracks.single().toTrack()?.durationMs)
        assertEquals(ConnectMessage.StateRequest, ConnectMessages.read(parse("""{"channel":"player-connect","type":"player_state_request"}""")))
        assertNull(ConnectMessages.read(parse("""{"channel":"library","type":"player_command"}""")))
    }

    @Test fun `the roster names the account's players, leaving out one it can't read`() {
        val roster = ConnectMessages.read(parse(
            """{"channel":"player-connect","type":"player_roster","selfClientId":"tv","devices":[
            {"clientId":"tv","writerId":"w","name":"SHIELD","kind":"desktop","canSetVolume":false,"outputLabel":null,"hasQueue":true},
            {"clientId":"p1","name":"Pat's iPhone","kind":"mobile"},{"name":"no id"},7]}""",
        )) as ConnectMessage.Roster
        assertEquals(listOf("SHIELD", "Pat's iPhone"), roster.devices.map { it.name })
        assertEquals("mobile", roster.devices.last().kind)
        assertEquals(emptyList<ConnectDevice>(), (ConnectMessages.read(parse("""{"channel":"player-connect","type":"player_roster"}""")) as ConnectMessage.Roster).devices)
    }

    @Test fun `a state sends nulls where Aurral needs them and its queue only when given`() {
        val plain = parse(ConnectMessages.state(state(null))).getValue("state").jsonObject
        assertEquals(JsonNull, plain["currentTrack"])
        assertEquals(JsonNull, plain["outputLabel"])
        assertEquals("false", plain["queueIncluded"]?.jsonPrimitive?.content)
        assertFalse("queue" in plain)
        val queued = QueuedTrack(song.toConnect("e1"))
        val full = parse(ConnectMessages.state(state(queued.track), listOf(queued), listOf(0))).getValue("state").jsonObject
        assertEquals(1, full.getValue("queue").jsonArray.size)
        assertEquals("true", full["queueIncluded"]?.jsonPrimitive?.content)
    }

    @Test fun `a result leaves out what it has nothing for`() {
        val command = ConnectMessage.Command("r", "c", ConnectCommand())
        assertEquals(setOf("type", "requestId", "toClientId", "ok"), parse(ConnectMessages.result(command, ConnectOutcome.OK)).keys)
        assertEquals("Queue changed on target device", parse(ConnectMessages.result(command, ConnectOutcome.STALE))["error"]?.jsonPrimitive?.content)
    }

    @Test fun `a long queue is cut to what fits around the current song`() {
        val sizes = List(1500) { 500 }
        val window = queueWindow(sizes, 100)
        assertEquals(80, window.first)
        assertTrue(window.count() * 500 <= CONNECT_QUEUE_BUDGET)
        assertEquals(1499, queueWindow(sizes, 1499).last)
        assertEquals(245, queueWindow(sizes, 1499).count())
        assertEquals(0..9, queueWindow(List(10) { 500 }, 5))
        assertEquals(1000, queueWindow(List(1500) { 10 }, 700).count())
        assertEquals(3..3, queueWindow(List(10) { CONNECT_QUEUE_BUDGET * 2 }, 3))
        assertTrue(queueWindow(emptyList(), 0).isEmpty())
    }

    @Test fun `the largest state stays under the server's limit`() {
        val long = "é".repeat(400)
        val songs = List(1000) { QueuedTrack(song.copy(title = long, artist = long, album = long).toConnect("entry-$it")) }
        val window = queueWindow(songs.map { it.bytes }, 500)
        val message = ConnectMessages.state(state(songs[500].track), songs.slice(window), window.toList())
        assertTrue(message.encodeToByteArray().size <= 128 * 1024)
    }

    @Test fun `reordering part of what is next keeps the rest in place`() {
        assertEquals(listOf("c", "b", "a", "d"), mergeReordered(listOf("a", "b", "c", "d"), listOf("c", "a")))
        assertNull(mergeReordered(listOf("a", "b"), listOf("x")))
        assertNull(mergeReordered(listOf("a", "b"), listOf("a", "a")))
        assertNull(mergeReordered(listOf("a"), emptyList()))
    }

    @Test fun `a device shows without its tag`() {
        assertEquals("Living Room", deviceLabel(connectWriterId("Living Room", "0a1b")))
        assertEquals("Aurral web 1a2b3c4d", deviceLabel("Aurral web 1a2b3c4d"))
    }

    /** A server's end of the socket: signs the client in, and records what it says. */
    private class ServerEnd : WebSocketListener() {
        val heard = LinkedBlockingQueue<JsonObject>()
        val socket = CompletableDeferred<WebSocket>()
        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket.complete(webSocket)
            webSocket.send("""{"type":"connected","clientId":"tv"}""")
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            heard += AurralJson.parseToJsonElement(text).jsonObject
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }
        fun next() = heard.poll(5, TimeUnit.SECONDS)
    }

    @Test fun `the socket signs in, hears commands, and comes back after a drop`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val ends = List(2) { ServerEnd() }
            ends.forEach { server.enqueue(MockResponse.Builder().webSocketUpgrade(it).build()) }
            val messages = LinkedBlockingQueue<ConnectMessage>()
            lateinit var socket: PlayerConnectSocket
            socket = PlayerConnectSocket(
                OkHttpClient(),
                Session(server.url("/aurral").toString(), "a token", headers = mapOf("CF-Access" to "id")),
                onConnected = { socket.send(ConnectMessages.hello("w", "TV")) },
                onMessage = { messages += it },
                retryBaseMs = 10,
            )
            val job = launch(Dispatchers.Default) { socket.run() }
            val request = server.takeRequest()
            assertEquals("/aurral/ws", request.url.encodedPath)
            assertEquals("a token", request.url.queryParameter("token"))
            assertEquals("id", request.headers["CF-Access"])
            assertEquals("subscribe", ends[0].next()?.get("type")?.jsonPrimitive?.content)
            assertEquals("player_hello", ends[0].next()?.get("type")?.jsonPrimitive?.content)
            ends[0].socket.await().send("""{"channel":"player-connect","type":"player_state_request","reason":"attach"}""")
            assertEquals(ConnectMessage.StateRequest, messages.poll(5, TimeUnit.SECONDS))

            ends[0].socket.await().close(1001, "restarting")
            assertEquals("subscribe", ends[1].next()?.get("type")?.jsonPrimitive?.content)
            job.cancelAndJoin()
            assertFalse(socket.send("late"))
        }
    }

    @Test fun `a refused session stops trying`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.close(4401, "Unauthorized") }
            }).build())
            val socket = PlayerConnectSocket(OkHttpClient(), Session(server.url("/").toString(), "old"), {}, {}, retryBaseMs = 10)
            withTimeout(5_000) { async(Dispatchers.Default) { socket.run() }.await() }
            assertEquals(1, server.requestCount)
        }
    }
}
