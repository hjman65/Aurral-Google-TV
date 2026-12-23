package com.aurral.tv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Runs the client against a real Aurral. Skipped unless AURRAL_TEST_URL,
 * AURRAL_TEST_USER and AURRAL_TEST_PASSWORD are set. The server needs at least
 * one Library album with a playable track.
 */
class LiveServerTest {
    companion object {
        private val url = System.getenv("AURRAL_TEST_URL")
        private val user = System.getenv("AURRAL_TEST_USER")
        private val password = System.getenv("AURRAL_TEST_PASSWORD")
        private var session: Session? = null
        private val http = defaultHttpClient("AurralTV-test") { session }
        private lateinit var api: AurralApi

        @BeforeClass @JvmStatic fun signIn() {
            assumeTrue("AURRAL_TEST_URL not set", !url.isNullOrBlank() && !user.isNullOrBlank() && !password.isNullOrBlank())
            runBlocking {
                val probe = AurralApi.probe(http, url!!)
                val login = AurralApi(http, probe.serverUrl).login(user!!, password!!)
                session = Session(probe.serverUrl, login.token, login.user)
                api = AurralApi(http, probe.serverUrl)
            }
        }
    }

    @Test fun `bootstrap with a session names the user`() = runBlocking {
        val bootstrap = api.bootstrap()
        assertEquals(SUPPORTED_API_VERSION, bootstrap.api?.version)
        assertEquals(user, bootstrap.user?.username)
    }

    @Test fun `an album plays end to end`() = runBlocking {
        val album = api.library("albums", sort = "name").albums.first()
        val tracks = api.albumTracks(album.id).map { it.toTrack(album) }
        assertEquals(album.trackCount, tracks.size)
        val track = tracks.first { it.streamPath != null }

        // The stream and the cover authenticate with the header alone.
        http.newCall(Request.Builder().url(api.resolve(track.streamPath)!!).header("Range", "bytes=0-1023").build()).execute().use {
            assertTrue("stream answered ${it.code}", it.code == 206 || it.code == 200)
            assertTrue(it.header("Content-Type").orEmpty().startsWith("audio/"))
        }
        http.newCall(Request.Builder().url(api.resolve(album.coverUrl)!!).build()).execute().use {
            assertEquals(200, it.code)
        }
    }

    @Test fun `artist queue, radio and search return playable tracks`() = runBlocking {
        val artist = api.library("artists").artists.first()
        val queue = api.artistQueue(artist.mbid ?: artist.id)
        assertTrue(queue.isNotEmpty())
        val radio = api.radio(trackIds = listOf(queue.first().libraryTrackId!!), limit = 5)
        assertTrue(radio.all { it.streamPath != null })
        val found = api.searchLibrary(queue.first().title)
        assertTrue(found.tracks.any { it.id == queue.first().libraryTrackId })
    }

    @Test fun `favorites round trip`() = runBlocking {
        val album = api.library("albums").albums.first()
        val track = api.albumTracks(album.id).first().toTrack(album)
        val id = assertNotNull(track.favoriteId).let { track.favoriteId!! }
        api.setFavorite(listOf(id), true)
        assertTrue(id in api.favoriteIds())
        assertTrue(api.library("tracks", favorite = true).tracks.any { "lib:${it.id}" == track.key })
        api.setFavorite(listOf(id), false)
        assertTrue(id !in api.favoriteIds())
    }

    @Test fun `play queue saves and a play is recorded`() = runBlocking {
        val tracks = api.artistQueue(api.library("artists").artists.first().let { it.mbid ?: it.id }).map { it.toTrack() }
        api.savePlayQueue(tracks.mapNotNull { it.streamPath }, current = 0, positionMs = 1234, device = "Google TV test")
        val saved = api.playQueue()
        assertEquals("Google TV test", saved?.changedBy)
        assertEquals(1234L, saved?.positionMs)
        api.recordPlay(tracks.first(), System.currentTimeMillis(), "google-tv")
        api.nowPlaying(tracks.first(), tracks.first().durationMs)
    }

    @Test fun `playlists, discover and activity read`() = runBlocking {
        val status = api.playlists()
        status.staticPlaylists.firstOrNull()?.let { playlist ->
            val jobs = api.playlistJobs(playlist.id)
            assertEquals(playlist.trackCount, jobs.size)
        }
        api.madeForYou()
        api.activity()
        api.recentArtists()
        Unit
    }

    @Test fun `listening settings read and round-trip`() = runBlocking {
        val before = api.listeningHistory()
        api.scrobbleStatus()
        val saved = api.updateListeningHistory(mapOf("listenbrainz" to "aurral-tv-test"))
        assertEquals("aurral-tv-test", saved.listenbrainz)
        val restored = api.updateListeningHistory(mapOf("listenbrainz" to before.listenbrainz))
        assertEquals(before.listenbrainz, restored.listenbrainz)
        assertEquals(DISCOVER_SECTION_IDS.size, api.discoverLayout().size)
    }

    @Test fun `another player finds this TV, sees its state and works it`() = runBlocking {
        val writer = connectWriterId("Test TV", "0a1b")
        val song = QueuedTrack(api.library("tracks", availableOnly = true).toTracks().first { it.isPlayable }.toConnect("e1"))
        val state = ConnectState(
            revision = 1, windowStart = 0, currentIndex = 0, currentTrack = song.track, isPlaying = true, isStarting = false,
            isLoading = false, position = 1.5, duration = 60.0, isShuffleEnabled = false, repeatMode = "off",
            autoplayEnabled = true, playbackError = null,
        )
        val asked = LinkedBlockingQueue<ConnectMessage>()
        lateinit var tv: PlayerConnectSocket
        tv = PlayerConnectSocket(
            http, session!!,
            onConnected = {
                tv.send(ConnectMessages.hello(writer, "Test TV"))
                tv.send(ConnectMessages.state(state, listOf(song), listOf(0)))
            },
            onMessage = { asked += it },
        )
        val running = launch(Dispatchers.IO) { tv.run() }

        // The phone's end, as Pocket speaks it.
        val heard = LinkedBlockingQueue<JsonObject>()
        val phone = http.newWebSocket(
            Request.Builder().url("${session!!.serverUrl}/ws?token=${session!!.token}").build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    heard += AurralJson.parseToJsonElement(text).jsonObject
                }
            },
        )
        fun hear(what: (JsonObject) -> Boolean): JsonObject {
            while (true) heard.poll(5, TimeUnit.SECONDS)!!.let { if (what(it)) return it }
        }
        fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull
        phone.send(ConnectMessages.subscribe())
        phone.send(ConnectMessages.hello("Phone", "Phone"))
        fun listed() = hear { it.text("type") == "player_roster" }.getValue("devices").jsonArray
            .map { it.jsonObject }.firstOrNull { it.text("writerId") == writer && it.text("trackTitle") != null }
        var device = listed()
        while (device == null) device = listed()
        assertEquals("Test TV", device.text("name"))
        assertEquals(song.track.title, device.text("trackTitle"))

        val id = device.text("clientId")
        phone.send("""{"type":"player_attach","targetClientId":"$id"}""")
        val seen = hear { it.text("type") == "player_state" }.getValue("state").jsonObject
        assertEquals(1, seen.getValue("queue").jsonArray.size)
        phone.send("""{"type":"player_command","requestId":"r1","targetClientId":"$id","command":{"type":"seek","position":12.5}}""")
        var message = asked.poll(5, TimeUnit.SECONDS)
        if (message == ConnectMessage.StateRequest) message = asked.poll(5, TimeUnit.SECONDS)
        val command = message as ConnectMessage.Command
        assertEquals(12.5, command.command.position!!, 0.0)
        tv.send(ConnectMessages.result(command, ConnectOutcome.OK))
        assertEquals("true", hear { it.text("type") == "player_command_result" }.text("ok"))

        // Leaving takes the TV off the list.
        running.cancelAndJoin()
        assertEquals(id, hear { it.text("type") == "player_detached" }.text("targetClientId"))
        phone.close(1000, null)
        Unit
    }
}
