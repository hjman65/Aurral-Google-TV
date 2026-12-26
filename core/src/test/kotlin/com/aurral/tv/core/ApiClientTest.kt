package com.aurral.tv.core

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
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

    @Test fun `a proxy page is reported, not parsed`() = runTest {
        server.enqueue(MockResponse(body = "<html>Just a moment...</html>"))
        try {
            AurralApi(http, base()).recentArtists()
            fail("expected an error")
        } catch (e: ApiException) {
            assertTrue(e.message, e.message.contains("web page"))
        }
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
}
