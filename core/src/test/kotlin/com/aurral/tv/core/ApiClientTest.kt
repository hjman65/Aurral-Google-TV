package com.aurral.tv.core

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private val server = MockWebServer()
    private val other = MockWebServer()
    private var session: Session? = null
    private lateinit var http: OkHttpClient

    @Before fun start() {
        server.start()
        other.start()
        http = defaultHttpClient("AurralTV-test") { session }
    }

    @After fun stop() {
        server.close()
        other.close()
    }

    private fun base() = server.url("/").toString().trimEnd('/')

    @Test fun `token goes only to the server's own origin`() {
        session = Session(base(), "secret")
        server.enqueue(MockResponse(body = "ok"))
        other.enqueue(MockResponse(body = "ok"))
        http.newCall(Request.Builder().url(server.url("/api/library/albums/1/cover")).build()).execute().close()
        http.newCall(Request.Builder().url(other.url("/image.jpg")).build()).execute().close()
        assertEquals("Bearer secret", server.takeRequest().headers["Authorization"])
        assertNull(other.takeRequest().headers["Authorization"])
    }

    @Test fun `a client for a session keeps its user after switching to another server`() {
        val first = Session(base(), "first")
        session = first
        val bound = http.forSession { first }
        session = Session(other.url("/").toString().trimEnd('/'), "second")
        server.enqueue(MockResponse(body = "ok"))
        other.enqueue(MockResponse(body = "ok"))
        bound.newCall(Request.Builder().url(server.url("/api/play-queue")).build()).execute().close()
        bound.newCall(Request.Builder().url(other.url("/api/play-queue")).build()).execute().close()
        assertEquals("Bearer first", server.takeRequest().headers["Authorization"])
        assertNull(other.takeRequest().headers["Authorization"])
    }

    @Test fun `radio spreads new songs through the Library's, and only when asked`() = runTest {
        val api = AurralApi(http, base())
        val mbid = "0f0c3b4e-1111-4222-8333-123456789abc"
        val owned = (1..5).joinToString { """{"id":"$it","title":"L$it","libraryTrackId":"$it","streamPath":"/library/stream/1/$it"}""" }
        server.enqueue(MockResponse(body = """{"tracks":[$owned],"newSongs":[{"id":"$mbid","title":"New","artist":"A","trackMbid":"$mbid","streamPath":"/previews?artistName=A&trackName=New"},{"id":"x","title":"Odd","streamPath":"/elsewhere"}]}"""))
        val station = api.radio(trackIds = listOf("9"), newSongEvery = 5, limit = 10, heard = listOf("dz:1", mbid))
        assertEquals(listOf("L1", "L2", "L3", "L4", "New", "L5"), station.map { it.title })
        val new = station[4]
        assertTrue(new.isWholeOnly && new.isPreview && new.isPlayable && !new.reportPlays)
        assertEquals("/api/previews?artistName=A&trackName=New", new.previewUrl)
        val asked = server.takeRequest().body!!.utf8()
        assertTrue(asked, asked.contains(""""limit":25,"newSongs":true,"heard":["$mbid"]"""))

        server.enqueue(MockResponse(body = """{"tracks":[$owned]}"""))
        assertEquals(5, api.radio(trackIds = listOf("9"), heard = listOf(mbid)).size)
        // An older server refuses what it doesn't know.
        assertFalse(server.takeRequest().body!!.utf8().contains("newSongs"))
    }

    @Test fun `new songs come as often as chosen`() {
        val library = (1..80).toList()
        val new = List(20) { 0 }
        for (every in listOf(2, 3, 5, 10)) {
            val station = mixNewSongs(library, new, every, 40)
            assertEquals(40, station.size)
            station.forEachIndexed { at, song -> assertEquals("$every: $at", (at + 1) % every == 0, song == 0) }
        }
        // With no more new songs, or a small Library, it is shorter of new ones and never only them.
        assertEquals(listOf(1, 0, 2, 3, 4), mixNewSongs(listOf(1, 2, 3, 4), listOf(0), 2, 50))
        assertEquals(listOf(1, 2, 0, 3), mixNewSongs(listOf(1, 2, 3), new, 3, 50))
        assertEquals(listOf(1, 2), mixNewSongs(listOf(1, 2), emptyList(), 5, 50))
    }

    @Test fun `new songs at random are never side by side nor far apart`() {
        for (seed in 1..50) {
            val station = mixNewSongs((1..80).toList(), List(20) { 0 }, NewSongs.RANDOM, 50, kotlin.random.Random(seed))
            assertEquals(50, station.size)
            val gaps = station.joinToString("") { if (it == 0) "n" else "l" }.split("n").dropLast(1).map { it.length }
            assertTrue("$gaps", gaps.size >= 6 && gaps.all { it in 1..7 })
        }
    }

    @Test fun `a song the Library doesn't have is starred by its recording`() = runTest {
        val api = AurralApi(http, base())
        val mbid = "0F0C3B4E-1111-4222-8333-123456789ABC"
        val song = Track(key = "clip:1", title = "New", artist = "A", album = " ", previewUrl = "/api/x", artistMbid = "dz:1", trackMbid = mbid, durationMs = 5)
        assertEquals("song:recording:${mbid.lowercase()}", song.savedSongId)
        assertNull(song.copy(trackMbid = "dz:5").savedSongId)
        assertNull(song.copy(libraryTrackId = "4").savedSongId)
        assertNull(song.copy(favoriteId = "song:x").savedSongId)
        // Starred by its place in a flow, Aurral would download it.
        for (id in listOf("flow-song:f:1", "shared-song:p:1")) {
            val listed = song.copy(favoriteId = id)
            assertTrue(listed.starringDownloads)
            assertEquals(song.savedSongId, listed.savedSongId)
            assertFalse(listed.copy(streamPath = "/playlists/stream/1").starringDownloads)
        }
        server.enqueue(MockResponse(body = """{"success":true}"""))
        api.setSavedFavorite(song, true)
        val sent = server.takeRequest()
        assertEquals("PUT /api/discover/favorites", "${sent.method} ${sent.url.encodedPath}")
        assertEquals("""{"item":{"kind":"song","id":"$mbid","name":"New","artistName":"A","durationMs":5},"starred":true}""", sent.body!!.utf8())
    }

    /** As Aurral does: a check while two others are going is refused as if there were no such song. */
    @Test fun `whole songs are looked for without the server refusing any`() = runTest {
        val going = java.util.concurrent.atomic.AtomicInteger()
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                if (!request.url.encodedPath.endsWith("/previews")) return MockResponse(code = 404)
                val busy = going.incrementAndGet() > 2
                if (!busy) Thread.sleep(30)
                going.decrementAndGet()
                return MockResponse(code = if (busy || request.url.queryParameter("trackName") == "T5") 404 else 204)
            }
        }
        val songs = (1..12).map { Track(key = "$it", title = "T$it", artist = "A").withPreview() }
        val checked = AurralApi(http, base()).withoutMissingPreviews(songs, wholeSongs = true)
        assertEquals(listOf("T5"), checked.filter { !it.isPlayable }.map { it.title })
    }

    @Test fun `playlist songs sort by when they were added`() {
        val songs = listOf("b" to 2L, "none" to null, "c" to 3L, "a" to 1L, "c2" to 3L).map { (id, at) -> PlaylistJob(id, addedAt = at) }
        assertEquals(listOf("a", "b", "c", "c2", "none"), songs.byAdded(newestFirst = false).map { it.id })
        assertEquals(listOf("c2", "c", "b", "a", "none"), songs.byAdded(newestFirst = true).map { it.id })
    }

    @Test fun `songs are found whatever the order of the words`() {
        fun song(title: String, artist: String, inLibrary: Boolean = false) = CatalogTrack("$title by $artist", title, artist, inLibrary = inLibrary)
        val found = (1..10).map { song("Echo $it", "Someone") } + song("Écho", "Kevin Abstract")
        for (query in listOf("echo kevin abstract", "kevin abstract echo", "Kevin abs echo")) {
            // Far down the catalogue's list, it still comes first.
            assertEquals(query, "Kevin Abstract", songsFor(query, found).first().artistName)
        }
        val wider = listOf(song("Big Wheels", "Kevin Abstract"), song("Echo (live)", "Kevin Abstract"), song("Echo", "Kevin Abstract"), song("Echo", "Kevin Abstract", inLibrary = true))
        val shown = songsFor("echo kevin abstract", found.take(10), wider)
        assertEquals(listOf("Echo", "Echo (live)"), shown.take(2).map { it.title })
        // Everything that was on screen still is.
        assertEquals(found.take(8), shown.drop(2))
    }

    @Test fun `a favorite without a file is listed once, with a preview`() = runTest {
        val mbid = "0f0c3b4e-1111-4222-8333-123456789abc"
        fun song(id: Int, identity: String, file: Boolean) = """{"id":$id,"title":"T$id","artistName":"A","identityKey":"$identity","albums":[{"albumId":"1"}],"files":[{"id":"$id","available":$file}]}"""
        val catalog = """{"entries":[{"kind":"catalog","item":{"kind":"song","id":"$mbid","name":"T1","artistName":"A"}}],"total":2,"trackTotal":1}"""
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = MockResponse(
                body = when {
                    request.url.encodedPath.endsWith("/favorites/page") -> catalog
                    request.url.queryParameter("availableOnly") == "false" -> """{"total":3,"tracks":[${song(3, "c", true)},${song(1, "recording:$mbid", false)},${song(2, "b", false)}]}"""
                    else -> """{"total":1,"tracks":[${song(3, "c", true)}]}"""
                },
            )
        }
        val found = AurralApi(http, base()).favoritesWithoutFile()
        assertEquals(listOf("T1", "T2"), found.map { it.title })
        assertTrue(found.all { it.isPreview && it.isPlayable })
    }

    @Test fun `saved favorites are read until all are found`() = runTest {
        val api = AurralApi(http, base())
        server.enqueue(MockResponse(body = """{"entries":[{"kind":"tracks","id":1},{"kind":"catalog","item":{"kind":"song","id":"a","name":"S","artistName":"A&B","albumId":"g","albumName":"L"}}],"pages":[],"total":5,"trackTotal":3}"""))
        server.enqueue(MockResponse(body = """{"entries":[{"kind":"catalog","item":{"kind":"song","id":"b","name":"T","artistName":"C"}}],"total":5,"trackTotal":3}"""))
        val found = api.savedFavorites()
        assertEquals(listOf("S", "T"), found.map { it.title })
        assertEquals("/api/deezer/preview?artist=A%26B&track=S&album=L", found[0].previewUrl)
        assertTrue(found.all { it.isPlayable && it.isPreview })
        assertEquals(2, server.requestCount)
    }

    @Test fun `a session is named by its user, or its address without sign-in`() {
        assertEquals("sam", Session("http://192.168.1.20:3001", "t", User(username = "sam")).displayName)
        assertEquals("192.168.1.20:3002", Session("http://192.168.1.20:3002").displayName)
    }

    @Test fun `errors carry Aurral's message and code`() = runTest {
        session = Session(base(), "t")
        server.enqueue(MockResponse(code = 401, body = """{"error":"reauth_required","message":"Confirm your password"}"""))
        var expired = false
        val api = AurralApi(http, base()).apply { onUnauthorized = { expired = true } }
        try {
            api.me()
            fail("expected an error")
        } catch (e: ApiException) {
            assertEquals(401, e.status)
            assertEquals("reauth_required", e.code)
            assertEquals("Confirm your password", e.message)
        }
        assertEquals(false, expired) // reauth_required is not a lost session

        server.enqueue(MockResponse(code = 401, body = """{"error":"Unauthorized"}"""))
        runCatching { api.library("albums") }
        assertTrue(expired)
    }

    @Test fun `Aurral's own playlists come from its Explore page, which may have none`() = runTest {
        val api = AurralApi(http, base())
        server.enqueue(MockResponse(body = """{"name":"Explore","forYou":[],"sections":[{"id":"cuts","name":"Deep cuts","total":9,"playlists":[{"provider":"discovery","id":"a","name":"A"},{"provider":"discovery","id":"a","name":"A"}]}]}"""))
        val row = api.explorePage().sections.single()
        assertEquals("Deep cuts", row.name)
        assertEquals(listOf("a"), row.playlists.map { it.id })
        server.enqueue(MockResponse(body = "null"))
        assertTrue(api.explorePage().sections.isEmpty())
        server.enqueue(MockResponse(body = "{}"))
        api.aurralPicks()
        repeat(2) { assertEquals("/api/discover/playlists/explore", server.takeRequest().url.encodedPath) }
        assertEquals("aurral", server.takeRequest().url.queryParameter("catalog"))
    }

    @Test fun `a proxy page is reported, not parsed`() = runTest {
        server.enqueue(MockResponse(body = "<html>Just a moment...</html>"))
        try {
            AurralApi(http, base()).recentArtists()
            fail("expected an error")
        } catch (e: ApiException) {
            assertTrue(e.message, e.message.contains("web page"))
        }
    }

    @Test fun `a mistyped address is explained`() = runTest {
        for (typed in listOf("nas:30o1", "192.168.1.20:99999", "192.168.1.20:3001:1", "fd00::1", "[fd00::1", "http://nas:port", "na[s")) {
            val error = runCatching { AurralApi.probe(http, typed) }.exceptionOrNull()
            assertTrue("$typed: $error", error is ApiException && error.message.contains("doesn't look right"))
        }
    }

    @Test fun `a header that can't be sent is left out rather than crashing`() = runTest {
        val headers = mapOf("CF-Id" to "id", "CF-Secret" to "café", "CF Name" to "x", "CF-Dash" to "a—b")
        session = Session(base(), "t", headers = headers)
        repeat(2) { server.enqueue(MockResponse(body = """{"user":{"id":1,"username":"sam"}}""")) }
        AurralApi(http, base()).me()
        AurralApi(defaultHttpClient("x") { null }.withProxyHeaders(listOf(base()), headers), base()).me()
        repeat(2) {
            val sent = server.takeRequest().headers
            assertEquals("id", sent["CF-Id"])
            assertNull(sent["CF-Secret"])
            assertNull(sent["CF-Dash"])
        }
        assertTrue(isSendableHeader("CF-Access-Client-Id", "abc.access"))
        assertFalse(isSendableHeader("CF-Access-Client-Id", "café"))
        assertFalse(isSendableHeader("CF Access", "id"))
    }

    @Test fun `probe refuses an older contract and an unfinished setup`() = runTest {
        server.enqueue(MockResponse(body = """{"status":"ok","api":{"version":1,"features":[]}}"""))
        val older = runCatching { AurralApi.probe(http, base()) }.exceptionOrNull()
        assertTrue(older?.message, older?.message?.contains("older Aurral") == true)

        server.enqueue(MockResponse(body = """{"status":"ok","onboardingRequired":true,"api":{"version":2}}"""))
        val setup = runCatching { AurralApi.probe(http, base()) }.exceptionOrNull()
        assertTrue(setup?.message, setup?.message?.contains("Finish setting up") == true)

        server.enqueue(MockResponse(body = """{"status":"ok","authRequired":true,"api":{"version":2,"features":["pairing"]}}"""))
        val found = AurralApi.probe(http, base())
        assertEquals(base(), found.serverUrl)
        assertTrue(found.bootstrap.hasFeature("pairing"))
        assertEquals("/api/health/bootstrap", server.takeRequest().url.encodedPath)
    }

    @Test fun `activity reads what can be cancelled, and cancels by job, album or all`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"view":"queue","total":2,"cancelable":1,"paused":false,"items":[
                {"id":"h1","kind":"track_download","title":"Song","status":"pending","jobId":"j 1","canControl":true,"inQueue":true},
                {"id":"g1","kind":"album_download","title":"Album","status":"processing","jobId":null,"libraryAlbumId":"42","inQueue":true}]}""",
            ),
        )
        val api = AurralApi(http, base())
        val page = api.activity()
        assertEquals(1, page.cancelable)
        assertEquals("j 1", page.items[0].jobId)
        assertTrue(page.items[0].canControl)
        assertEquals("42", page.items[1].libraryAlbumId)

        repeat(3) { server.enqueue(MockResponse(body = """{"cancelled":1}""")) }
        server.takeRequest()
        api.cancelJob("j 1")
        api.cancelAlbum("42")
        api.cancelAllDownloads()
        listOf("/playlists/jobs/j%201/cancel", "/library/albums/42/cancel", "/playlists/jobs/cancel").forEach { path ->
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertTrue(request.url.encodedPath, request.url.encodedPath.endsWith(path))
        }
    }

    @Test fun `playlist changes go to the playlist routes`() = runTest {
        val api = AurralApi(http, base())
        server.enqueue(MockResponse(body = """{"success":true,"playlistId":"p 1","queued":true}"""))
        val track = Track("lib:7", "Song", "Artist", libraryTrackId = "7", libraryAlbumId = "3")
        assertEquals("p 1", api.createPlaylist(" Mine ", listOf(track)))
        val created = server.takeRequest()
        assertEquals("/api/playlists/static-playlists", created.url.encodedPath)
        assertEquals(
            """{"name":"Mine","tracks":[{"trackName":"Song","artistName":"Artist","libraryTrackId":"7","libraryAlbumId":"3"}]}""",
            created.body!!.utf8(),
        )
        repeat(6) { server.enqueue(MockResponse(body = "{}")) }
        api.addToPlaylist("p 1", listOf(track))
        api.removeFromPlaylist("p 1", "j")
        api.reorderPlaylist("p 1", listOf("b", "a"))
        api.renamePlaylist("p 1", "New")
        api.deletePlaylist("p 1")
        api.retryJob("j")
        val root = "/api/playlists/static-playlists/p%201"
        listOf("POST $root/tracks", "DELETE $root/tracks/j", "PUT $root/track-order", "PUT $root", "DELETE $root", "POST /api/playlists/jobs/j/retry")
            .forEach { expected -> server.takeRequest().let { assertEquals(expected, "${it.method} ${it.url.encodedPath}") } }
    }

    @Test fun `songs and albums are deleted with their files`() = runTest {
        val api = AurralApi(http, base())
        repeat(2) { server.enqueue(MockResponse(body = """{"success":true}""")) }
        api.deleteTrack("7")
        api.deleteAlbum("3")
        assertEquals("DELETE /api/library/tracks/7", server.takeRequest().let { "${it.method} ${it.url.encodedPath}" })
        val album = server.takeRequest()
        assertEquals("DELETE /api/library/albums/3", "${album.method} ${album.url.encodedPath}")
        assertEquals("true", album.url.queryParameter("deleteFiles"))
    }

    @Test fun `who may delete, and what`() {
        assertFalse(User().canDeleteSongs || User().canDeleteAlbums)
        assertTrue(User(role = "admin").let { it.canDeleteSongs && it.canDeleteAlbums })
        assertTrue(User(permissions = Permissions(deleteTrack = true)).let { it.canDeleteSongs && !it.canDeleteAlbums })
        assertTrue(User(permissions = Permissions(deleteAlbum = true)).let { it.canDeleteSongs && it.canDeleteAlbums })
        val file = TrackFile("1", albumId = "3", available = true)
        fun song(vararg sources: String) = LibTrack("7", files = listOf(file), sources = sources.toList()).toTrack()
        assertTrue(song().isDeletable && song("aurral").isDeletable && song("aurral", "readonly").isDeletable)
        assertFalse(song("readonly").isDeletable)
        assertFalse("nothing to delete", LibTrack("7").toTrack().isDeletable)
    }

    @Test fun `only the owner or an admin manages a playlist`() {
        val playlist = StaticPlaylist("p", ownerUserId = 1, importSource = ImportSource("spotify", syncEnabled = true))
        assertTrue(playlist.isSynced)
        assertTrue(playlist.isManagedBy(User(id = 1)))
        assertTrue(playlist.isManagedBy(User(id = 2, role = "admin")))
        assertEquals(false, playlist.isManagedBy(User(id = 2)))
    }

    @Test fun `library reads send the contract's required parameters`() = runTest {
        server.enqueue(MockResponse(body = """{"kind":"albums","page":1,"total":0,"hasMore":false}"""))
        AurralApi(http, base()).library("albums", sort = "newest", direction = "asc", favorite = true, pageSize = 500)
        val url = server.takeRequest().url
        assertEquals("albums", url.queryParameter("kind"))
        assertEquals("100", url.queryParameter("pageSize"))
        assertEquals("true", url.queryParameter("favorite"))
        assertEquals("all", url.queryParameter("source"))
    }

    @Test fun `proxy headers and token stay off a redirect to another host`() {
        session = Session(base(), "secret", headers = mapOf("CF-Access-Client-Id" to "id"))
        server.enqueue(MockResponse(code = 302, headers = okhttp3.Headers.headersOf("Location", other.url("/clip.mp3").toString())))
        other.enqueue(MockResponse(body = "ok"))
        http.newCall(Request.Builder().url(server.url("/api/playlists/stream/1")).build()).execute().close()
        val first = server.takeRequest()
        assertEquals("id", first.headers["CF-Access-Client-Id"])
        assertEquals("Bearer secret", first.headers["Authorization"])
        val second = other.takeRequest()
        assertNull(second.headers["CF-Access-Client-Id"])
        assertNull(second.headers["Authorization"])
    }

    @Test fun `passwords, codes and tokens don't follow a redirect`() = runTest {
        val api = AurralApi(http, base())
        val sends = listOf<suspend () -> Any?>(
            { api.login("sam", "hunter2") },
            { api.pair("123456") },
            { api.changePassword("old", "new") },
            { api.linkScrobbler("listenbrainz", "t") },
        )
        for (send in sends) for (code in listOf(302, 307, 308)) {
            server.enqueue(MockResponse(code = code, headers = okhttp3.Headers.headersOf("Location", other.url("/api/auth/login").toString())))
            try {
                send()
                fail("expected an error")
            } catch (e: ApiException) {
                assertEquals(code, e.status)
                assertTrue(e.message, e.message.contains("another address"))
            }
        }
        assertEquals(sends.size * 3, server.requestCount)
        assertEquals(0, other.requestCount)
    }

    @Test fun `sign-in still works, with proxy headers for the server itself`() = runTest {
        server.enqueue(MockResponse(body = """{"token":"t","user":{"id":1,"username":"sam"}}"""))
        val login = AurralApi(http.withProxyHeaders(listOf(base()), mapOf("CF-Access" to "id")), base()).login("sam", "hunter2")
        assertEquals("t", login.token)
        val request = server.takeRequest()
        assertEquals("id", request.headers["CF-Access"])
        assertEquals("""{"username":"sam","password":"hunter2"}""", request.body!!.utf8())
    }

    @Test fun `probing keeps proxy headers from another port of the same host`() = runTest {
        server.enqueue(MockResponse(code = 307, headers = okhttp3.Headers.headersOf("Location", other.url("/api/health/bootstrap").toString())))
        other.enqueue(MockResponse(body = """{"status":"ok","authRequired":true,"api":{"version":2}}"""))
        AurralApi.probe(http, base(), mapOf("CF-Access" to "id"))
        assertEquals("id", server.takeRequest().headers["CF-Access"])
        assertNull(other.takeRequest().headers["CF-Access"])
    }

    @Test fun `proxy headers follow a standard http server to https, and nothing else`() {
        fun takes(server: String, url: String) = takesProxyHeaders(server, url.toHttpUrl())
        assertTrue(takes("http://nas.lan/aurral", "http://nas.lan/api/x"))
        assertTrue(takes("http://nas.lan", "https://nas.lan/api/x"))
        assertFalse(takes("https://nas.lan", "http://nas.lan/api/x"))
        assertFalse(takes("http://nas.lan:3001", "https://nas.lan/api/x"))
        assertFalse(takes("https://nas.lan", "https://nas.lan:8443/api/x"))
        assertFalse(takes("https://nas.lan", "https://evil.example/api/x"))
    }

    @Test fun `loudness comes from a HEAD request's header`() = runTest {
        server.enqueue(MockResponse(headers = okhttp3.Headers.headersOf("X-Aurral-Loudness", "-9.5")))
        assertEquals(-9.5, AurralApi(http, base()).streamLoudness("/library/stream/1/2")!!, 0.001)
        val request = server.takeRequest()
        assertEquals("HEAD", request.method)
        assertEquals("/api/library/stream/1/2", request.url.encodedPath)
        server.enqueue(MockResponse(code = 404))
        assertNull(AurralApi(http, base()).streamLoudness("/library/stream/1/3"))
    }

    @Test fun `a blank listening-history value clears that service`() = runTest {
        server.enqueue(MockResponse(body = """{"listenbrainz":null,"koito":null}"""))
        AurralApi(http, base()).updateListeningHistory(mapOf("listenbrainz" to "  "))
        val body = server.takeRequest().body!!.utf8()
        assertEquals("""{"listenbrainz":null}""", body)
    }

    @Test fun `a stored layout is completed like the server does`() {
        val layout = normalizeDiscoverLayout(
            listOf(DiscoverLayoutEntry("globalTop", false), DiscoverLayoutEntry("globalTop", true), DiscoverLayoutEntry("removed", true)),
        )
        assertEquals(DISCOVER_SECTION_IDS.size, layout.size)
        assertEquals(DiscoverLayoutEntry("globalTop", false), layout.first())
        assertTrue(layout.drop(1).all { it.enabled })
        assertEquals(DISCOVER_SECTION_IDS, normalizeDiscoverLayout(null).map { it.id })
    }

    @Test fun `a Library shuffle is drawn by the server, each page leaving out the ones before`() = runTest {
        fun page(ids: IntRange, more: Boolean) = MockResponse(
            body = ids.joinToString(",", """{"tracks":[""", """],"hasMore":$more}""") { """{"id":"$it","libraryTrackId":$it}""" },
        )
        server.enqueue(page(1..100, true))
        server.enqueue(page(101..130, false))
        val drawn = AurralApi(http, base()).randomLibraryTracks(LibrarySource(genre = "jazz"))
        assertEquals((1..130).map { "$it" }, drawn.map { it.id })
        val first = server.takeRequest()
        assertEquals("/api/library/tracks/queue", first.url.encodedPath)
        val asked = first.body!!.utf8()
        assertTrue(asked, asked.contains("\"shuffle\":true") && asked.contains("\"genre\":\"jazz\"") && !asked.contains("exclude"))
        assertTrue(server.takeRequest().body!!.utf8().contains("\"exclude\":[\"1\",\"2\","))
    }

    @Test fun `a play says which Library album it is from, however the song was found`() = runTest {
        val api = AurralApi(http, base())
        suspend fun reported(track: Track): String? {
            server.enqueue(MockResponse(body = "{}"))
            api.recordPlay(track, 1, "google-tv")
            return Regex(""""albumId":"?([^",}]+)""").find(server.takeRequest().body!!.utf8())?.groupValues?.get(1)
        }
        val song = Track("lib:9", "Song", "Artist")
        assertEquals("4", reported(song.copy(libraryAlbumId = "4", streamPath = "/library/stream/4/9")))
        assertEquals("4", reported(song.copy(streamPath = "/library/stream/4/9")))
        assertEquals("null", reported(song.copy(streamPath = "/playlists/stream/5")))
    }
}
