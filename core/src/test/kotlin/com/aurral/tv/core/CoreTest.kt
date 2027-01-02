package com.aurral.tv.core

import kotlinx.serialization.decodeFromString
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    @Test fun `versions compare number by number`() {
        assertTrue(compareVersions("0.2.2", "0.2.1") > 0)
        assertTrue(compareVersions("0.10.0", "0.9.9") > 0)
        assertTrue(compareVersions("v0.2.1", "0.2.1") == 0)
        assertTrue(compareVersions("0.2", "0.2.0") == 0)
        assertTrue(compareVersions("0.2.0", "0.2.1") < 0)
        assertTrue(compareVersions("0.3.0-beta.1", "0.3.0") < 0)
        assertTrue(compareVersions("0.3.0-beta.1", "0.2.9") > 0)
        assertTrue(compareVersions("0.3.0-beta.2", "0.3.0-beta.1") > 0)
    }

    @Test fun `bare LAN address tries http first`() {
        assertEquals(
            listOf("http://192.168.1.20:3001", "https://192.168.1.20:3001"),
            ServerAddress.candidates(" 192.168.1.20:3001/ "),
        )
    }

    @Test fun `public host is tried over https only`() {
        assertEquals(listOf("https://music.example.com"), ServerAddress.candidates("music.example.com"))
        assertEquals(listOf("https://music.example.com:3001"), ServerAddress.candidates("music.example.com:3001"))
        // Plain http to a public host only when typed out.
        assertEquals(listOf("http://music.example.com"), ServerAddress.candidates("http://music.example.com"))
    }

    @Test fun `scheme is kept and api suffix dropped`() {
        assertEquals(listOf("https://x.example.com/aurral"), ServerAddress.candidates("https://x.example.com/aurral/api/"))
    }

    @Test fun `local names and tailscale count as local`() {
        listOf("nas", "nas.local", "aurral.lan", "box.tail1234.ts.net", "100.101.1.2", "10.0.0.2", "172.20.1.1").forEach {
            assertTrue(it, ServerAddress.isLocal(it))
        }
        listOf("8.8.8.8", "music.example.com", "172.40.1.1").forEach { assertFalse(it, ServerAddress.isLocal(it)) }
    }

    @Test fun `only private IPv6 addresses count as local`() {
        listOf("[::1]", "[0:0:0:0:0:0:0:1]", "[fd7a:115c:a1e0::1]", "[FC00::1]", "[fe80::1]", "[febf::1]", "[::ffff:192.168.1.20]").forEach {
            assertTrue(it, ServerAddress.isLocal(it))
        }
        listOf("[2607:f8b0:4005:805::200e]", "[2001:db8::1]", "[fec0::1]", "[::ffff:8.8.8.8]", "[::]", "[fd]", "[").forEach {
            assertFalse(it, ServerAddress.isLocal(it))
        }
        assertEquals(listOf("https://[2607:f8b0::1]:3001"), ServerAddress.candidates("[2607:f8b0::1]:3001"))
        assertEquals(listOf("http://[fd00::1]:3001", "https://[fd00::1]:3001"), ServerAddress.candidates("[fd00::1]:3001"))
    }

    @Test fun `a redirect only ever moves a server from http to https on its own host`() {
        fun after(server: String, answered: String) = ServerAddress.afterRedirect(server, answered.toHttpUrl())
        val path = "/api/health/bootstrap"
        assertEquals("https://nas.lan", after("http://nas.lan", "https://nas.lan$path"))
        assertEquals("https://nas.lan:8443/aurral", after("http://nas.lan:3001/aurral", "https://nas.lan:8443/aurral$path"))
        assertEquals("http://nas.lan", after("http://nas.lan", "http://nas.lan$path"))
        assertEquals("http://nas.lan", after("http://nas.lan", "http://nas.lan:8080$path"))
        assertEquals("http://nas.lan", after("http://nas.lan", "https://evil.example$path"))
        assertEquals("https://nas.lan", after("https://nas.lan", "http://nas.lan$path"))
        assertEquals("https://nas.lan", after("https://nas.lan", "https://nas.lan:8443$path"))
    }

    @Test fun `other schemes are refused`() {
        assertEquals(emptyList<String>(), ServerAddress.candidates("ftp://nas"))
        for (nothing in listOf("   ", "http://", "https://", "/", "/api")) assertEquals(nothing, emptyList<String>(), ServerAddress.candidates(nothing))
    }
}

class EncodingTest {
    @Test fun `favorite ids match the server's encoding`() {
        // From a real Aurral 3.3 playlist job's favoriteId.
        assertEquals(
            "song:name:track:name%20album%20name%20artist%20mira%20solvay%20glasshouse:1:2:fern",
            favoriteEntityId("song", "name:track:name album name artist mira solvay glasshouse:1:2:fern"),
        )
        assertEquals("album:release-group:48117b90", favoriteEntityId("album", "release-group:48117b90"))
        assertEquals("a%26b%2Fc!~*'()%C3%A9", encodeURIComponent("a&b/c!~*'()é"))
    }

    @Test fun `durations format like a player`() {
        assertEquals("3:07", formatDuration(187_000))
        assertEquals("1:02:45", formatDuration(3_765_000))
        assertEquals("--:--", formatDuration(null))
    }
}

class PlayTrackerTest {
    private fun listen(tracker: PlayTracker, from: Int, to: Int, duration: Double): List<PlayTracker.Heard> =
        (from..to).map { tracker.hear(it.toDouble(), duration) }

    @Test fun `half of a short track is a play, counted once`() {
        val tracker = PlayTracker()
        val heard = listen(tracker, 0, 60, 100.0)
        assertEquals(1, heard.count { it.played })
        assertTrue(heard[50].played)
        assertEquals(1, heard.count { it.nowPlaying })
    }

    @Test fun `four minutes is a play on a long track`() {
        val heard = listen(PlayTracker(), 0, 300, 1200.0)
        assertTrue(heard[240].played)
        assertFalse(heard[239].played)
    }

    @Test fun `seeking adds no listening`() {
        val tracker = PlayTracker()
        listen(tracker, 0, 10, 100.0)
        assertFalse(tracker.hear(80.0, 100.0).played) // a 70 s jump with no seek flag
        assertFalse(tracker.hear(90.0, 100.0, seeked = true).played)
        assertEquals(10.0, tracker.listenedSeconds, 0.001)
    }

    @Test fun `short clips never count`() {
        assertTrue(listen(PlayTracker(), 0, 30, 30.0).none { it.played })
    }

    @Test fun `resuming announces now playing again`() {
        val tracker = PlayTracker()
        listen(tracker, 0, 5, 100.0)
        tracker.pause()
        assertFalse(tracker.hear(5.0, 100.0).nowPlaying) // first report after resume only sets the position
        assertTrue(tracker.hear(6.0, 100.0).nowPlaying)
    }

    @Test fun `synced lyric line follows the position`() {
        val lyrics = Lyrics(true, listOf(LyricLine(1000, "a"), LyricLine(5000, "b"), LyricLine(9000, "c")))
        assertEquals(-1, lyrics.lineAt(500))
        assertEquals(0, lyrics.lineAt(1000))
        assertEquals(1, lyrics.lineAt(8999))
        assertEquals(2, lyrics.lineAt(60_000))
        assertEquals(-1, lyrics.copy(synced = false).lineAt(60_000))
    }
}

class TrackMappingTest {
    // Trimmed from a real `GET /api/library?kind=tracks` row (Aurral 3.3).
    private val row = """
        {"id":2,"identityKey":"name:track:release group 48117b90:1:2:aerodynamic","mbid":null,"title":"Aerodynamic",
         "artistName":"Daft Punk","artistMbid":"056e4f3e-d505-4dad-8ec1-d04f521cbb56","monitored":false,
         "albums":[{"albumId":1,"discNumber":1,"trackNumber":2}],
         "files":[{"id":2,"albumId":1,"source":"readonly","format":"flac","size":568922,"durationMs":52000,
                   "quality":{"format":"FLAC","bitrate":96130,"sampleRate":44100,"bitsPerSample":16},"available":true}],
         "available":true,"libraryArtistId":1,"userFavorite":false,"somethingNew":{"x":1}}
    """.trimIndent()

    @Test fun `library row becomes a playable track`() {
        val track = AurralJson.decodeFromString<LibTrack>(row).toTrack()
        assertEquals("lib:2", track.key)
        assertEquals("/library/stream/1/2", track.streamPath)
        assertEquals("/api/library/albums/1/cover", track.artworkUrl)
        assertEquals(52_000L, track.durationMs)
        assertEquals("flac", track.format)
        assertEquals("1", track.libraryArtistId)
        assertEquals("song:name:track:release%20group%2048117b90:1:2:aerodynamic", track.favoriteId)
    }

    @Test fun `a track without a readable file doesn't stream`() {
        val missing = AurralJson.decodeFromString<LibTrack>(row.replace("\"available\":true}]", "\"available\":false}]"))
        assertNull(missing.toTrack().streamPath)
    }

    @Test fun `playlist jobs play files, saved ones play clips`() {
        val done = PlaylistJob(id = "a b", trackName = "Fern", artistName = "Mira", status = "done").toTrack(recordHistory = false)
        assertEquals("/playlists/stream/a%20b", done.streamPath)
        assertFalse(done.reportPlays)
        val saved = PlaylistJob(id = "x", trackName = "T", artistName = "A", status = "saved", albumMbid = "rg").toTrack()
        assertNull(saved.streamPath)
        assertEquals("/api/playlists/stream/x", saved.previewUrl)
        assertEquals("/api/artists/release-group/rg/cover/image?artist=A", saved.artworkUrl)
        assertFalse(PlaylistJob(id = "y", status = "failed").toTrack().isPlayable)
    }

    @Test fun `a song with only a preview has an address for the whole song`() {
        val clip = Track(key = "clip:1", title = "Rock & Roll", artist = "A+B", album = "C", previewUrl = "/api/deezer/preview?artist=A", durationMs = 1000)
        assertEquals("/api/previews?artistName=A%2BB&trackName=Rock+%26+Roll&albumName=C&durationMs=1000", clip.wholePreviewPath())
        val mbid = "0f0c3b4e-1111-4222-8333-123456789abc"
        assertTrue(clip.copy(trackMbid = mbid).wholePreviewPath()!!.contains("&trackMbid=$mbid"))
        // The server refuses an id of another kind, and a length of nothing.
        assertEquals("/api/previews?artistName=A%2BB&trackName=Rock+%26+Roll", clip.copy(album = " ", trackMbid = "dz:5", durationMs = 0).wholePreviewPath())
        assertNull(clip.copy(streamPath = "/library/stream/1/2").wholePreviewPath())
        assertNull(clip.copy(previewUrl = "https://elsewhere.example/a.mp3").wholePreviewPath())
        assertNull(clip.copy(previewUrl = null).wholePreviewPath())
        assertNull(clip.copy(title = " ").wholePreviewPath())
        // From a phone's radio, which already asks for the whole song.
        val whole = clip.copy(previewUrl = "/api/previews?artistName=X&trackName=Y")
        assertTrue(whole.isWholeOnly)
        assertEquals(whole.previewUrl, whole.wholePreviewPath())
    }

    @Test fun `api resolves every kind of path`() {
        val api = AurralApi(okhttp3.OkHttpClient(), "http://nas:3001/aurral")
        assertEquals("http://nas:3001/aurral/api/library/stream/1/2", api.resolve("/library/stream/1/2"))
        assertEquals("http://nas:3001/aurral/api/library/albums/1/cover?v=1", api.resolve("/api/library/albums/1/cover?v=1"))
        assertEquals("https://cdn.example/x.jpg", api.resolve("https://cdn.example/x.jpg"))
        assertNull(api.resolve(""))
    }
}
