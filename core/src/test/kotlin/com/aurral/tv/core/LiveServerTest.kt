package com.aurral.tv.core

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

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
}
