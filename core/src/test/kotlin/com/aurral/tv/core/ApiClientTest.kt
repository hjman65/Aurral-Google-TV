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

    @Test fun `library reads send the contract's required parameters`() = runTest {
        server.enqueue(MockResponse(body = """{"kind":"albums","page":1,"total":0,"hasMore":false}"""))
        AurralApi(http, base()).library("albums", sort = "newest", direction = "asc", favorite = true, pageSize = 500)
        val url = server.takeRequest().url
        assertEquals("albums", url.queryParameter("kind"))
        assertEquals("100", url.queryParameter("pageSize"))
        assertEquals("true", url.queryParameter("favorite"))
        assertEquals("all", url.queryParameter("source"))
    }
}
