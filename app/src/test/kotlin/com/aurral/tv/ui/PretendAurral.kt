package com.aurral.tv.ui

import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** An Aurral server with six albums, forty songs and artists, and a saved queue, for the screen tests. */
class PretendAurral : AutoCloseable {
    private val server = MockWebServer()

    /** Hold back the saved queue until this opens, as a slow server does. */
    @Volatile var queueGate = CountDownLatch(0)

    /** How many albums the Library has: from A to Z, a page at a time when there are more than six. */
    @Volatile var albums = 6

    /** A letter none of those albums are under: they are under the next one, or the one before Z. */
    @Volatile var missing: Char? = null

    /** How long each part of the Library takes to come, on a slow server. */
    @Volatile var slowMs = 0L

    /** The album last played. */
    @Volatile var lastPlayed: Int? = null

    /** Each request as `METHOD /path`, with whose token it had. */
    val requests = CopyOnWriteArrayList<Pair<String, String?>>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath.removePrefix("/api")
                requests += "${request.method} $path" to request.headers["Authorization"]?.removePrefix("Bearer ")
                return answer(path, request)
            }
        }
        server.start()
    }

    val url get() = server.url("/").toString().trimEnd('/')

    fun session(name: String, id: Long) = Session(url, token = "token-$name", user = User(id, name))

    private fun answer(path: String, request: RecordedRequest): MockResponse = when (path) {
        "/health/bootstrap" -> {
            val name = request.headers["Authorization"]?.removePrefix("Bearer token-")
            val user = name?.let { ""","user":{"id":${if (it == "ana") 1 else 2},"username":"$it"}""" }.orEmpty()
            json("""{"status":"ok","authRequired":true,"api":{"version":2,"features":[]}$user}""")
        }
        "/play-queue" -> {
            queueGate.await(20, TimeUnit.SECONDS)
            json("""{"queue":{"changed":1,"changedBy":"Phone","currentIndex":0,"tracks":[{"id":"1","title":"Song","artist":"Artist","streamPath":"/library/stream/1/1"}]}}""")
        }
        "/library" -> if (request.url.queryParameter("kind") in listOf("tracks", "artists")) {
            val songs = (1..40).joinToString { """{"id":"$it","title":"Song $it","artistName":"Artist $it","available":true,"files":[{"id":"$it","available":true}]}""" }
            val artists = (1..40).joinToString { """{"id":"$it","name":"Artist $it"}""" }
            json("""{"page":1,"total":40,"hasMore":false,"tracks":[$songs],"artists":[$artists]}""")
        } else if (request.url.queryParameter("kind") == "albums" && albums > 6) {
            Thread.sleep(slowMs)
            val page = request.url.queryParameter("page")!!.toInt()
            val size = request.url.queryParameter("pageSize")!!.toInt()
            val shown = (0 until albums).drop((page - 1) * size).take(size)
            json("""{"kind":"albums","page":$page,"total":$albums,"hasMore":${page * size < albums},"albums":[${shown.joinToString { """{"id":"${it + 1}","title":"${albumTitle(it)}","albumArtist":"Artist"}""" }}]}""")
        } else {
            val albums = (1..6).map { """{"id":"$it","title":"Album $it","albumArtist":"Artist $it"}""" }
            val asked = request.url.queryParameter("albumId")
            val played = request.url.queryParameter("sort") == "played"
            val shown = when {
                request.url.queryParameter("kind") != "albums" -> emptyList()
                asked != null -> listOf(albums[asked.toInt() - 1])
                played -> albums.sortedBy { it != albums.getOrNull((lastPlayed ?: 0) - 1) }
                else -> albums
            }
            json("""{"kind":"albums","page":1,"total":${shown.size},"hasMore":false,"albums":[${shown.joinToString()}]}""")
        }
        // Aurral knows the album by its Library id, and otherwise files the play under none.
        "/play-events" -> {
            lastPlayed = Regex(""""albumId":"?(\d+)""").find(request.body?.utf8().orEmpty())?.groupValues?.get(1)?.toInt()
            json("{}")
        }
        "/auth/logout" -> json("{}")
        else -> MockResponse(code = 404, body = """{"error":"not_found"}""")
    }

    /** As many albums under each letter, in order. */
    fun albumTitle(index: Int): String = "${('A' + index * 26 / albums).let { if (it != missing) it else if (it == 'Z') 'Y' else it + 1 }} album ${index.toString().padStart(4, '0')}"

    private fun json(body: String) = MockResponse(body = body)

    override fun close() {
        queueGate.countDown()
        server.close()
    }
}
