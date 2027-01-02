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

    /** What the account is, for the bootstrap to say: an admin may delete. */
    @Volatile var role = "user"

    /** Whether there is a flow, of a song that can be found in full and one that can't. */
    @Volatile var flow = false

    /** Whether there is a playlist, of songs added on different days. */
    @Volatile var playlist = false

    /** What the server says it can do. */
    @Volatile var features = emptyList<String>()

    /** The ids of songs and albums deleted, and whether the next delete is refused, as for a read-only folder. */
    val deleted = CopyOnWriteArrayList<String>()
    @Volatile var refuseDelete = false

    /** Refuse to show the Library and playlists, as a server in trouble does. */
    @Volatile var broken = false

    /** The album last played. */
    @Volatile var lastPlayed: Int? = null

    /** Whether a song the Library doesn't have is a favorite. */
    @Volatile var savedSong = false

    /** Songs the Library lists but has no file of. */
    @Volatile var withoutFile = emptySet<Int>()

    /** What the last radio was asked for with. */
    @Volatile var radioAsked: String? = null

    /** Each request as `METHOD /path`, with whose token it had. */
    val requests = CopyOnWriteArrayList<Pair<String, String?>>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath.removePrefix("/api")
                requests += "${request.method} $path" to request.headers["Authorization"]?.removePrefix("Bearer ")
                if (broken && (path.startsWith("/library") || path.startsWith("/playlists"))) return MockResponse(code = 500, body = """{"error":"broken"}""")
                return answer(path, request)
            }
        }
        server.start()
    }

    val url get() = server.url("/").toString().trimEnd('/')

    fun session(name: String, id: Long) = Session(url, token = "token-$name", user = User(id, name, role))

    private fun answer(path: String, request: RecordedRequest): MockResponse = if (request.method == "DELETE") delete(path) else when (path) {
        "/health/bootstrap" -> {
            val name = request.headers["Authorization"]?.removePrefix("Bearer token-")
            val user = name?.let { ""","user":{"id":${if (it == "ana") 1 else 2},"username":"$it","role":"$role"}""" }.orEmpty()
            json("""{"status":"ok","authRequired":true,"api":{"version":2,"features":[${features.joinToString { "\"$it\"" }}]}$user}""")
        }
        "/library/favorites" -> json(if (request.method == "POST") """{"changedIds":[]}""" else "{}")
        "/discover/favorites" -> if (request.method == "PUT") {
            savedSong = request.body!!.utf8().contains("\"starred\":true")
            json("{}")
        } else {
            json("""{"keys":[${if (savedSong) "\"song:recording:$SONG\"" else ""}]}""")
        }
        "/library/favorites/page" -> json("""{"entries":[${if (savedSong) """{"kind":"catalog","item":{"kind":"song","id":"$SONG","name":"Not mine","artistName":"Artist"}}""" else ""}],"total":${if (savedSong) 1 else 0},"trackTotal":0}""")
        "/play-queue" -> {
            queueGate.await(20, TimeUnit.SECONDS)
            json("""{"queue":{"changed":1,"changedBy":"Phone","currentIndex":0,"tracks":[{"id":"1","title":"Song","artist":"Artist","streamPath":"/library/stream/1/1"}]}}""")
        }
        "/library" -> if (request.url.queryParameter("kind") in listOf("tracks", "artists")) {
            val left = (1..40).filter { "tracks/$it" !in deleted }
            val songs = left.joinToString { """{"id":"$it","title":"Song $it","artistName":"Artist $it","available":true,"albums":[{"albumId":"1"}],"files":[{"id":"$it","available":${it !in withoutFile}}]}""" }
            val artists = (1..40).joinToString { """{"id":"$it","name":"Artist $it"${if (it == 1) ""","mbid":"$ARTIST"""" else ""}}""" }
            json("""{"page":1,"total":${left.size},"hasMore":false,"tracks":[$songs],"artists":[$artists]}""")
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
                else -> albums.filterIndexed { index, _ -> "albums/${index + 1}" !in deleted }
            }
            json("""{"kind":"albums","page":1,"total":${shown.size},"hasMore":false,"albums":[${shown.joinToString()}],"genres":[{"name":"Rock"}]}""")
        }
        "/playlists/status" -> json(if (playlist) """{"staticPlaylists":[{"id":"p","name":"Road trip","trackCount":3,"ownerUserId":1}]}""" else if (flow) """{"flows":[{"id":"f","name":"Weekly flow","enabled":true}]}""" else "{}")
        "/playlists/jobs/p" -> json("[" + listOf("Middle" to 1_700_000_000_000, "Undated" to null, "Newest" to 1_750_000_000_000, "Oldest" to 1_600_000_000_000).joinToString { (name, at) -> """{"id":"$name","trackName":"$name","artistName":"Artist","status":"done","addedAt":$at}""" } + "]")
        "/library/albums/lookup/batch" -> json("{}")
        "/playlists/jobs/f" -> json("[" + listOf("Found", "Lost").joinToString { """{"id":"$it","trackName":"$it","artistName":"Artist","status":"saved","favoriteId":"flow-song:f:$it"${if (it == "Found") ""","trackMbid":"$SONG"""" else ""}}""" } + "]")
        "/deezer/preview" -> MockResponse(code = if (request.url.queryParameter("track") == "Song 3") 404 else 200)
        "/previews" -> MockResponse(code = if (request.url.queryParameter("trackName") == "Lost") 404 else 204)
        "/discover/playlists/explore" -> {
            val topics = """"moods":[{"id":"mood-calm","name":"Calm"}],"genres":[{"id":"channel-jazz","name":"Jazz"}],"scenes":[{"id":"scenes","name":"A"},{"id":"scenes","name":"B"}],"decades":[]"""
            val all = request.url.queryParameter("section") != null
            val list = (if (all) listOf("First", "Second") else listOf("First")).joinToString { """{"provider":"discovery","id":"$it","name":"$it calm"}""" }
            when (request.url.queryParameter("category")) {
                null -> json("""{"forYou":[],"sections":[{"id":"cuts","name":"Deep cuts","total":1,"playlists":[{"provider":"discovery","id":"a","name":"Aurral's playlist"}]}],$topics}""")
                "mood-calm" -> json("""{"name":"Calm","sections":[{"id":"picks","name":"Calm picks","total":2,"playlists":[$list]}],$topics}""")
                "moods" -> json("""{"name":"Moods","sections":[],$topics}""")
                else -> json("null")
            }
        }
        "/discover/playlists" -> if (request.url.queryParameter("catalog") == "aurral") {
            json("""{"forYou":[{"provider":"discovery","id":"b","name":"Aurral's pick"}],"categories":[]}""")
        } else {
            json("""{"forYou":[],"categories":[{"id":"pop","name":"From Deezer","playlists":[{"provider":"deezer","id":"1","name":"Deezer's playlist"}]}]}""")
        }
        // Aurral knows the album by its Library id, and otherwise files the play under none.
        "/play-events" -> {
            lastPlayed = Regex(""""albumId":"?(\d+)""").find(request.body?.utf8().orEmpty())?.groupValues?.get(1)?.toInt()
            json("{}")
        }
        "/library/radio" -> {
            radioAsked = request.body?.utf8()
            json("""{"tracks":[]}""")
        }
        "/library/artists/1/appearances" -> json("""{"tracks":[{"id":"90","libraryTrackId":"90","libraryAlbumId":"77","title":"Guest song","artist":"Host","album":"Host album","streamPath":"/library/stream/77/90","albumArtist":null}]}""")
        "/artists/$ARTIST/appears-on" -> json("""{"items":[{"id":"4f0c3b4e-1111-4222-8333-123456789abc","title":"Older","first-release-date":"2001","artist-credit":[{"name":"Host","artist":{"name":"Host"}}]},{"id":"5f0c3b4e-1111-4222-8333-123456789abc","title":"Newer","first-release-date":"2020-01-01","artist-credit":[{"name":"Host"}]}],"offset":0,"hasMore":false}""")
        "/search/library" -> json("{}")
        "/search/unified" -> if (request.url.queryParameter("musicbrainz") != null) {
            json("""{"tracks":[{"id":"2f0c3b4e-1111-4222-8333-123456789abc","title":"Echo","artistName":"Kevin"},{"id":"3f0c3b4e-1111-4222-8333-123456789abc","title":"Other","artistName":"Kevin"}]}""")
        } else json("""{"tracks":[{"id":"$SONG","title":"Found","artistName":"Artist"},{"id":"1f0c3b4e-1111-4222-8333-123456789abc","title":"Song 3","artistName":"Artist"}]}""")
        "/auth/logout" -> json("{}")
        else -> MockResponse(code = 404, body = """{"error":"not_found"}""")
    }

    private fun delete(path: String): MockResponse {
        if (refuseDelete) return MockResponse(code = 409, body = """{"error":"Read-only file","message":"This file is in a read-only folder."}""")
        deleted += path.removePrefix("/library/")
        return json("""{"success":true}""")
    }

    /** As many albums under each letter, in order. */
    fun albumTitle(index: Int): String = "${('A' + index * 26 / albums).let { if (it != missing) it else if (it == 'Z') 'Y' else it + 1 }} album ${index.toString().padStart(4, '0')}"

    private fun json(body: String) = MockResponse(body = body)

    private companion object {
        const val ARTIST = "6f0c3b4e-1111-4222-8333-123456789abc"
        const val SONG = "0f0c3b4e-1111-4222-8333-123456789abc"
    }

    override fun close() {
        queueGate.countDown()
        server.close()
    }
}
