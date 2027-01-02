package com.aurral.tv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Every playable song of the Library, or the part [spec] picks in the terms of [AurralApi.libraryQueue]. */
@kotlinx.serialization.Serializable
data class LibrarySource(val spec: JsonObject) {
    constructor(favorite: Boolean = false, status: String? = null, genre: String? = null, query: String? = null) : this(
        buildJsonObject {
            if (favorite) put("favorite", true)
            status?.let { put("status", it) }
            genre?.let { put("genre", it) }
            query?.let { put("query", it) }
        },
    )
}

/**
 * Whether [songs] are the queue of [known] ones, or a stretch of it, as when a phone hands back
 * the queue it had from here: it sends as few as [STRETCH_LEAST] of them, and may have added a
 * few. An album that happens to be in [known] is too short to count.
 */
fun isStretchOf(songs: Collection<String>, known: Collection<String>): Boolean {
    val have = known.toSet()
    val asked = songs.toSet()
    if (have.isEmpty() || asked.size < minOf(have.size, STRETCH_LEAST)) return false
    return asked.count { it in have } >= asked.size * 0.8
}

private const val STRETCH_LEAST = 20

/** The app contract version this client is built against. */
const val SUPPORTED_API_VERSION = 2

/** The most songs Aurral sends in a page of a Library queue. */
const val LIBRARY_QUEUE_PAGE = 100

/** A signed-in server: its origin, and the session token when auth is on. */
@Serializable
data class Session(
    /** Origin plus any reverse-proxy path, without `/api`: `http://192.168.1.20:3001`. */
    val serverUrl: String,
    /** Null on a server that doesn't require sign-in. */
    val token: String? = null,
    val user: User? = null,
    /** The server's app-contract features, from its bootstrap. */
    val features: List<String> = emptyList(),
    val serverVersion: String? = null,
    /** Headers a reverse proxy in front of Aurral needs, such as Cloudflare Access service tokens. */
    val headers: Map<String, String> = emptyMap(),
) {
    fun hasFeature(name: String): Boolean = name in features

    /** The server's address without its scheme, as people know it. */
    val address: String get() = serverUrl.substringAfter("://")

    /** Who this is on the TV: the username, or the server's address when it has no sign-in. */
    val displayName: String get() = user?.username?.takeIf { it.isNotBlank() } ?: address

    /** Whether [other] is the same user on the same server, whatever their tokens. */
    fun isSameUser(other: Session): Boolean =
        serverUrl == other.serverUrl && user?.id == other.user?.id && user?.username == other.user?.username
}

class ApiException(
    val status: Int,
    override val message: String,
    /** Aurral's short label, such as `reauth_required`. */
    val code: String? = null,
) : Exception(message) {
    val isUnauthorized: Boolean get() = status == 401 && code != "reauth_required"
}

/** Whether HTTP allows this header. OkHttp throws at one it doesn't, such as a value with an accent or a long dash. */
fun isSendableHeader(name: String, value: String): Boolean = runCatching { Headers.headersOf(name, value) }.isSuccess

/** Without any that can't be sent, as one saved before the app checked them would crash it at every request. */
internal fun Map<String, String>.sendable(): Map<String, String> = filter { (name, value) -> isSendableHeader(name, value) }

/**
 * Adds the session token and any proxy headers to requests for the signed-in
 * server's own origin, so images and audio authenticate without putting the
 * token in a URL. It runs as a network interceptor, once per hop, so a
 * redirect to another host (such as a preview clip) never carries them.
 */
class AuthInterceptor(private val session: () -> Session?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val current = session() ?: return chain.proceed(request)
        val server = current.serverUrl.toHttpUrlOrNull() ?: return chain.proceed(request)
        val url = request.url
        if (url.scheme != server.scheme || url.host != server.host || url.port != server.port) {
            return chain.proceed(request)
        }
        val builder = request.newBuilder()
        current.headers.sendable().forEach { (name, value) -> if (request.header(name) == null) builder.header(name, value) }
        val token = current.token
        if (token != null && request.header("Authorization") == null) builder.header("Authorization", "Bearer $token")
        return chain.proceed(builder.build())
    }
}

fun defaultHttpClient(userAgent: String, session: () -> Session?): OkHttpClient =
    OkHttpClient.Builder()
        // Enough for the lookups behind a jump to a letter to go out together; five by default.
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
        }
        .addNetworkInterceptor(AuthInterceptor(session))
        .build()

/**
 * A client that authenticates as [session] in place of the one this client was
 * made with, sharing its connections. Requests still running when the listener
 * switches user keep going out as the user who started them.
 */
fun OkHttpClient.forSession(session: () -> Session?): OkHttpClient =
    newBuilder().apply {
        networkInterceptors().removeAll { it is AuthInterceptor }
        addNetworkInterceptor(AuthInterceptor(session))
    }.build()

/**
 * A client that also sends [headers] to [servers], once per hop, for a server
 * behind a proxy before there is a session to carry them. They are secrets, so
 * they go to those servers' own origins only, not to another port of the host.
 */
fun OkHttpClient.withProxyHeaders(servers: Collection<String>, headers: Map<String, String>): OkHttpClient =
    if (headers.isEmpty()) this
    else newBuilder().addNetworkInterceptor { chain ->
        val request = chain.request()
        if (servers.none { takesProxyHeaders(it, request.url) }) return@addNetworkInterceptor chain.proceed(request)
        val builder = request.newBuilder()
        headers.sendable().forEach { (name, value) -> builder.header(name, value) }
        chain.proceed(builder.build())
    }.build()

/** Whether [url] is at [server]'s origin, or at the standard https one its standard http one redirects to. */
internal fun takesProxyHeaders(server: String, url: HttpUrl): Boolean {
    val origin = server.toHttpUrlOrNull() ?: return false
    if (url.host != origin.host) return false
    return (url.scheme == origin.scheme && url.port == origin.port) ||
        (!origin.isHttps && origin.port == 80 && url.isHttps && url.port == 443)
}

/** The result of finding an Aurral server at an address someone typed. */
data class ServerProbe(val serverUrl: String, val bootstrap: Bootstrap)

/**
 * Aurral's JSON API, as one signed-in session sees it. [http] must carry the
 * session's token, which [defaultHttpClient] adds for the server's origin.
 */
class AurralApi(
    private val http: OkHttpClient,
    val serverUrl: String,
) {
    private val apiRoot: HttpUrl = "${serverUrl.trimEnd('/')}/api/".toHttpUrlOrNull()
        ?: throw IllegalArgumentException("Not a server address: $serverUrl")

    /**
     * Aurral looks for two whole songs at a time, and answers 404 to a check beyond those as if
     * there were no such song. One at a time leaves room for the song that is playing.
     */
    private val wholeChecks = Semaphore(1)

    /** Called when the server says the session is gone, so the app can sign out. */
    var onUnauthorized: (() -> Unit)? = null

    /**
     * An absolute URL for a path Aurral gave: absolute already, `/api/…`, or
     * relative to `/api` as stream paths are. Null for a blank path.
     */
    fun resolve(path: String?): String? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        val base = serverUrl.trimEnd('/')
        return if (path.startsWith("/api/")) base + path else "$base/api${if (path.startsWith("/")) "" else "/"}$path"
    }

    // ------------------------------------------------------------ transport

    private fun url(path: String, params: Map<String, Any?>): HttpUrl {
        val builder = apiRoot.newBuilder()
        val (pathPart, query) = path.trimStart('/').split('?', limit = 2).let { it[0] to it.getOrNull(1) }
        pathPart.split('/').filter { it.isNotEmpty() }.forEach { builder.addEncodedPathSegment(it) }
        query?.split('&')?.forEach { pair ->
            val (k, v) = pair.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            builder.addEncodedQueryParameter(k, v)
        }
        params.forEach { (key, value) -> if (value != null) builder.addQueryParameter(key, value.toString()) }
        return builder.build()
    }

    @PublishedApi
    internal suspend fun call(
        method: String,
        path: String,
        params: Map<String, Any?> = emptyMap(),
        body: String? = null,
        timeoutMs: Long? = null,
        /** False for a request with a password or another secret in its body, which a redirect would send elsewhere. */
        followRedirects: Boolean = true,
        /** Told the address that answered, after any redirects. */
        onAnswer: ((HttpUrl) -> Unit)? = null,
    ): String {
        val requestBody: RequestBody? = when {
            body != null -> body.toRequestBody(JSON)
            method == "GET" || method == "DELETE" -> null
            else -> "{}".toRequestBody(JSON)
        }
        val request = Request.Builder()
            .url(url(path, params))
            .method(method, requestBody)
            .header("Accept", "application/json")
            .build()
        val base = if (followRedirects) http else noRedirects
        val client = if (timeoutMs != null) base.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build() else base
        val text: String
        val code: Int
        try {
            // The body is read here too, so all of it happens off the caller's
            // thread: Android refuses network reads on the main thread.
            val (status, body) = withContext(Dispatchers.IO) {
                client.newCall(request).executeAsync().use { response ->
                    onAnswer?.invoke(response.request.url)
                    response.code to response.body.string()
                }
            }
            code = status
            text = body
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(0, "Can't reach the server. Check that it's on and the address is right.").apply { initCause(e) }
        }
        if (!followRedirects && code in 300..399) {
            throw ApiException(code, "The server sent this to another address, so nothing secret was passed on. Connect with the server's own address, starting with https:// if it uses that.")
        }
        if (code !in 200..299) {
            val (label, message) = errorOf(text)
            val error = ApiException(code, message ?: label ?: "The server answered $code", label)
            if (error.isUnauthorized && !path.startsWith("auth/") && !path.startsWith("/auth/")) {
                onUnauthorized?.invoke()
            }
            throw error
        }
        val trimmed = text.trimStart()
        if (trimmed.isNotEmpty() && !trimmed.startsWith("{") && !trimmed.startsWith("[") && trimmed.trimEnd() != "null") {
            throw ApiException(code, "The server sent a web page, not Aurral data. A proxy or login page may be in the way.")
        }
        return text
    }

    private fun errorOf(text: String): Pair<String?, String?> = try {
        val obj = AurralJson.parseToJsonElement(text) as? JsonObject
        val label = (obj?.get("error") as? JsonPrimitive)?.content
        val message = (obj?.get("message") as? JsonPrimitive)?.content
        label to message
    } catch (_: Exception) {
        null to null
    }

    @PublishedApi
    internal suspend inline fun <reified T> get(path: String, params: Map<String, Any?> = emptyMap()): T =
        decode(call("GET", path, params))

    @PublishedApi
    internal suspend inline fun <reified B, reified T> send(method: String, path: String, body: B): T =
        decode(call(method, path, body = AurralJson.encodeToString(serializer<B>(), body)))

    /** Reads JSON off the caller's thread: a long answer read on the main thread would hold up the screen. */
    @PublishedApi
    internal suspend inline fun <reified T> decode(text: String): T = try {
        withContext(Dispatchers.Default) { AurralJson.decodeFromString(serializer<T>(), text.ifBlank { "{}" }) }
    } catch (e: IllegalArgumentException) {
        throw ApiException(200, "The server sent data this app doesn't understand.")
    }

    // ------------------------------------------------------------ auth

    suspend fun bootstrap(onAnswer: ((HttpUrl) -> Unit)? = null): Bootstrap =
        decode(call("GET", "health/bootstrap", timeoutMs = 10_000, onAnswer = onAnswer))

    /** Sends a [body] that holds a secret, to this server and nowhere it redirects to. */
    private suspend fun callWithSecret(method: String, path: String, body: JsonObject): String =
        call(method, path, body = body.toString(), followRedirects = false)

    suspend fun login(username: String, password: String): LoginResponse =
        decode(callWithSecret("POST", "auth/login", buildJsonObject { put("username", username); put("password", password) }))

    /** Trade a one-time pairing code, made on a device already signed in, for a session. */
    suspend fun pair(code: String): LoginResponse =
        decode(callWithSecret("POST", "auth/pair", buildJsonObject { put("code", code) }))

    suspend fun me(): MeResponse = get("auth/me")

    suspend fun logout() {
        call("POST", "auth/logout")
    }

    // ------------------------------------------------------------ library

    suspend fun library(
        kind: String,
        page: Int = 1,
        pageSize: Int = 60,
        sort: String? = null,
        direction: String? = null,
        artistId: String? = null,
        albumId: String? = null,
        genre: String? = null,
        favorite: Boolean = false,
        availableOnly: Boolean? = null,
        query: String? = null,
        // monitored, unmonitored or missing (albums missing tracks).
        status: String? = null,
    ): LibraryPage = get(
        "library",
        mapOf(
            "kind" to kind,
            "page" to page,
            "pageSize" to pageSize.coerceIn(1, 100),
            "source" to "all",
            "sort" to sort,
            "direction" to direction,
            "artistId" to artistId,
            "albumId" to albumId,
            "genre" to genre,
            "favorite" to if (favorite) "true" else null,
            "availableOnly" to availableOnly,
            "query" to query,
            "status" to status,
            "compact" to "true",
        ),
    )

    /** Every Library track of one artist, downloaded or not, following the pages. */
    suspend fun artistTracks(artistId: String): List<LibTrack> {
        val tracks = mutableListOf<LibTrack>()
        var page = 1
        while (true) {
            val result = library("tracks", page = page, pageSize = 100, artistId = artistId, availableOnly = false)
            tracks += result.tracks
            if (!result.hasMore || result.tracks.isEmpty()) return tracks
            page += 1
        }
    }

    /** Every track of one Library album, in album order, following the pages. */
    suspend fun albumTracks(albumId: String): List<LibTrack> {
        val tracks = mutableListOf<LibTrack>()
        var page = 1
        while (true) {
            val result = library("tracks", page = page, pageSize = 100, albumId = albumId, availableOnly = false)
            tracks += result.tracks
            if (!result.hasMore || result.tracks.isEmpty()) return tracks
            page += 1
        }
    }

    suspend fun album(albumId: String): LibAlbum? =
        library("albums", pageSize = 1, albumId = albumId, availableOnly = false).albums.firstOrNull()

    /**
     * Deletes a song's files on the server, for everyone there. Aurral won't
     * download it again. Refused with a 409 when it is only in a read-only folder.
     */
    suspend fun deleteTrack(trackId: String) {
        call("DELETE", "library/tracks/${urlSegment(trackId)}")
    }

    /** The same for an album. Without its files gone too, the next scan would bring it back. */
    suspend fun deleteAlbum(albumId: String) {
        call("DELETE", "library/albums/${urlSegment(albumId)}", mapOf("deleteFiles" to true))
    }

    /** Every album of one Library artist. */
    suspend fun artistAlbums(artistId: String): Pair<LibArtist?, List<LibAlbum>> {
        val albums = mutableListOf<LibAlbum>()
        var artist: LibArtist? = null
        var page = 1
        while (true) {
            val result = library("albums", page = page, pageSize = 100, artistId = artistId, availableOnly = false, sort = "released")
            artist = artist ?: result.artists.firstOrNull { it.id == artistId }
            albums += result.albums
            if (!result.hasMore || result.albums.isEmpty()) return artist to albums
            page += 1
        }
    }

    suspend fun artistLookup(mbid: String, name: String? = null): ArtistLookup =
        get("library/lookup/${urlSegment(mbid)}", mapOf("artistName" to name))

    /**
     * The Library's songs by an artist on other artists' albums, for a server with
     * `artistAppearsOnTracks`. An artist with no albums of their own is found by [mbid].
     */
    suspend fun artistAppearances(artistId: String?, mbid: String?, name: String): List<Track> {
        val tracks = when {
            artistId != null -> get<QueueTracksResponse>("library/artists/${urlSegment(artistId)}/appearances").tracks
            mbid != null -> artistLookup(mbid, name).appearsOnTracks
            else -> emptyList()
        }
        // A song on two albums comes twice.
        return tracks.map { it.toTrack() }.distinctBy { it.key }
    }

    /** Other artists' releases an artist is on, from Aurral's catalogue, newest first. */
    suspend fun artistAppearsOn(mbid: String): List<ReleaseGroup> =
        send<JsonObject, AppearsOnResponse>("POST", "artists/${urlSegment(mbid)}/appears-on", buildJsonObject { put("limit", 24) })
            .items.sortedByDescending { it.firstReleaseDate ?: "" }

    suspend fun albumLookup(releaseGroupMbids: List<String>): Map<String, AlbumLookup> =
        if (releaseGroupMbids.isEmpty()) emptyMap()
        else send(
            "POST",
            "library/albums/lookup/batch",
            buildJsonObject { put("mbids", buildJsonArray { releaseGroupMbids.take(100).forEach { add(JsonPrimitive(it)) } }) },
        )

    /** Every playable Library track by an artist, album by album. Takes an MBID or a Library id. */
    suspend fun artistQueue(artistRef: String): List<QueueTrack> =
        get<QueueTracksResponse>("library/artists/${urlSegment(artistRef)}/queue").tracks

    suspend fun recentArtists(): List<RecentArtist> = get("library/recent")

    suspend fun setFavorite(ids: List<String>, starred: Boolean) {
        send<JsonObject, JsonObject>(
            "POST",
            "library/favorites",
            buildJsonObject {
                put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
                put("starred", starred)
            },
        )
    }

    /** Every favorite's id, those of songs the Library doesn't have among them on a server that keeps them. */
    suspend fun favoriteIds(): Set<String> = coroutineScope {
        val saved = async { runCatching { get<SavedKeys>("discover/favorites").keys }.getOrDefault(emptyList()) }
        val owned = get<FavoritesWire>("library/favorites").let { it.artistIds + it.albumIds + it.songIds }
        (owned + saved.await().filter { it.startsWith("song:") }).toSet()
    }

    /**
     * Stars or unstars a song the Library doesn't have, on a server with `songFavorites`.
     * Aurral keeps its name and where it is from; nothing is downloaded.
     */
    suspend fun setSavedFavorite(track: Track, starred: Boolean) {
        send<JsonObject, JsonObject>(
            "PUT",
            "discover/favorites",
            buildJsonObject {
                put("item", buildJsonObject {
                    put("kind", "song")
                    put("id", track.trackMbid)
                    put("name", track.title.take(500))
                    put("artistName", track.artist.take(500))
                    // The server refuses the song over an id of another kind, or an empty name.
                    track.artistMbid?.takeIf(::isMbid)?.let { put("artistId", it) }
                    track.album?.takeIf { it.isNotBlank() }?.let { put("albumName", it.take(500)) }
                    track.albumMbid?.takeIf(::isMbid)?.let { put("albumId", it) }
                    track.durationMs?.takeIf { it > 0 }?.let { put("durationMs", it) }
                })
                put("starred", starred)
            },
        )
    }

    /**
     * Every favorite song there is no file of, to play as previews: those the Library doesn't
     * have, newest first, and then those it lists but is missing. One can be both.
     */
    suspend fun favoritesWithoutFile(): List<Track> = coroutineScope {
        val missing = async { missingFavorites() }
        val saved = savedFavorites()
        val ids = saved.mapTo(HashSet()) { it.savedSongId }
        saved + missing.await().filter { it.favoriteId !in ids }.map { it.withPreview() }
    }

    private suspend fun missingFavorites(): List<Track> {
        val withFile = library("tracks", pageSize = 1, favorite = true).total
        val found = mutableListOf<Track>()
        var page = 1
        while (true) {
            val result = library("tracks", page = page, pageSize = 100, favorite = true, availableOnly = false)
            found += result.toTracks().filter { it.streamPath == null }
            // They come among the others, so it reads on only until it has them all.
            if (!result.hasMore || result.tracks.isEmpty() || found.size >= result.total - withFile) return found
            page += 1
        }
    }

    /** The favorite songs the Library doesn't have, newest first. */
    suspend fun savedFavorites(): List<Track> {
        val found = mutableListOf<Track>()
        var page = 1
        while (true) {
            val result = get<FavoritesPage>("library/favorites/page", mapOf("type" to "tracks", "songs" to 1, "page" to page, "pageSize" to 100))
            found += result.entries.mapNotNull { it.item }.filter { it.kind == "song" }.map { it.toTrack() }
            // They come among the Library's, so it reads on only until it has them all.
            if (result.entries.isEmpty() || found.size >= result.total - result.trackTotal) return found
            page += 1
        }
    }

    /**
     * The next batch of a station seeded by Library tracks, albums or artists.
     * Aurral leaves out [exclude] and the seed tracks themselves. On a server
     * with `radioNewSongs`, every [newSongEvery]th song (see [NewSongs]) is from outside
     * the Library, other than those whose MBIDs are in [heard]. A server with
     * `playlistRadio` also takes a playlist or flow as the seed, [playlistId].
     */
    suspend fun radio(
        trackIds: List<String> = emptyList(),
        albumIds: List<String> = emptyList(),
        artists: List<RadioArtist> = emptyList(),
        exclude: List<String> = emptyList(),
        limit: Int = 25,
        newSongEvery: Int = NewSongs.OFF,
        heard: Collection<String> = emptyList(),
        playlistId: String? = null,
    ): List<Track> = send<JsonObject, QueueTracksResponse>(
        "POST",
        "library/radio",
        buildJsonObject {
            if (playlistId != null) put("playlistId", playlistId)
            if (trackIds.isNotEmpty()) put("trackIds", buildJsonArray { trackIds.forEach { add(JsonPrimitive(it)) } })
            if (albumIds.isNotEmpty()) put("albumIds", buildJsonArray { albumIds.forEach { add(JsonPrimitive(it)) } })
            if (artists.isNotEmpty()) {
                put("artists", buildJsonArray {
                    artists.forEach { a ->
                        add(buildJsonObject {
                            a.id?.let { put("id", it) }
                            a.mbid?.let { put("mbid", it) }
                            a.name?.let { put("name", it) }
                        })
                    }
                })
            }
            if (exclude.isNotEmpty()) put("exclude", buildJsonArray { exclude.takeLast(500).forEach { add(JsonPrimitive(it)) } })
            // Aurral makes a fifth of a station new, so a longer one has enough to pick from for any spacing.
            put("limit", (if (newSongEvery == NewSongs.OFF) limit else limit * 5 / 2).coerceIn(1, 100))
            if (newSongEvery != NewSongs.OFF) {
                put("newSongs", true)
                // The server refuses the request over an id of another kind, or too many.
                put("heard", buildJsonArray { heard.filter(::isMbid).toList().takeLast(500).forEach { add(JsonPrimitive(it)) } })
            }
        },
    ).let { station ->
        val tracks = station.tracks.map { it.toTrack() }
        if (newSongEvery == NewSongs.OFF) tracks else mixNewSongs(tracks, station.newSongs.mapNotNull { it.toNewSong() }, newSongEvery, limit)
    }

    /**
     * A page of the Library songs a web player's [spec] picks, such as every
     * favorite, newest first. Shuffled, Aurral draws at random, leaving out
     * [exclude]; in order, the page starts at [offset].
     */
    suspend fun libraryQueue(spec: JsonObject, shuffle: Boolean, offset: Int, exclude: List<String>): QueueTracksResponse =
        send(
            "POST",
            "library/tracks/queue",
            buildJsonObject {
                for (name in listOf("source", "query", "genre", "status", "artistId", "favorite", "sort")) {
                    spec[name]?.takeIf { it !is JsonNull }?.let { put(name, it) }
                }
                put("shuffle", shuffle)
                put("limit", LIBRARY_QUEUE_PAGE)
                if (shuffle) {
                    if (exclude.isNotEmpty()) put("exclude", buildJsonArray { exclude.forEach { add(JsonPrimitive(it)) } })
                } else {
                    spec["direction"]?.takeIf { it !is JsonNull }?.let { put("direction", it) }
                    put("offset", offset)
                }
            },
        )

    /**
     * Up to [most] Library songs drawn at random by Aurral from [source].
     * Each page leaves out the ones before it.
     */
    suspend fun randomLibraryTracks(source: LibrarySource = LibrarySource(), most: Int = 3 * LIBRARY_QUEUE_PAGE): List<QueueTrack> {
        val drawn = LinkedHashMap<String, QueueTrack>()
        while (drawn.size < most) {
            val page = libraryQueue(source.spec, shuffle = true, offset = 0, exclude = drawn.values.mapNotNull { it.libraryTrackId })
            val before = drawn.size
            page.tracks.forEach { drawn.putIfAbsent(it.id, it) }
            if (!page.hasMore || drawn.size == before) break
        }
        return drawn.values.take(most)
    }

    /** Ask Aurral to fetch an album it doesn't have yet. */
    suspend fun requestAlbum(albumMbid: String, albumName: String, artistMbid: String, artistName: String): RequestAlbumResponse =
        send(
            "POST",
            "library/albums/request",
            buildJsonObject {
                put("albumMbid", albumMbid)
                put("albumName", albumName)
                put("artistMbid", artistMbid)
                put("artistName", artistName)
            },
        )

    /** Monitors a Library album, which makes Aurral search for the songs it is missing. */
    suspend fun monitorAlbum(albumId: String) {
        send<JsonObject, JsonObject>("PUT", "library/albums/${urlSegment(albumId)}", buildJsonObject { put("monitored", true) })
    }

    suspend fun requestTrack(track: Track): TrackRequestResponse = send(
        "POST",
        "library/downloads/track",
        buildJsonObject {
            put("artistName", track.artist)
            put("trackName", track.title)
            track.album?.let { put("albumName", it) }
            track.artistMbid?.let { put("artistMbid", it) }
            track.albumMbid?.let { put("albumMbid", it) }
            track.trackMbid?.let { put("trackMbid", it) }
            track.durationMs?.let { put("durationMs", it) }
            // A song the Library lists without a file is searched for again in its place.
            track.libraryTrackId?.let { put("libraryTrackId", it) }
        },
    )

    // ------------------------------------------------------------ metadata

    suspend fun artistDetails(mbid: String): ArtistDetails = get("artists/${urlSegment(mbid)}", mapOf("mode" to "core"))

    suspend fun artistPreview(mbid: String, artistName: String?): List<PreviewTrack> =
        get<PreviewTracksResponse>("artists/${urlSegment(mbid)}/preview", mapOf("artistName" to artistName)).tracks

    suspend fun similarArtists(mbid: String, limit: Int = 16): List<SimilarArtist> =
        get<SimilarArtistsResponse>("artists/${urlSegment(mbid)}/similar", mapOf("limit" to limit)).artists

    /**
     * Whether a preview link leads to a clip. Aurral looks the song up on Deezer and
     * redirects to the clip, or answers 404 when there is none; the redirect isn't
     * followed. Null when it can't tell, as on a timeout.
     */
    suspend fun previewExists(previewUrl: String): Boolean? {
        val url = resolve(previewUrl) ?: return false
        // Only Aurral's own lookups can be asked; a direct link is taken on trust.
        if (!url.startsWith(serverUrl.trimEnd('/') + "/api/deezer/preview")) return true
        return finds(url, timeoutSeconds = 15)
    }

    /**
     * Has the server find the whole song at [wholePreviewPath] and load its start, so
     * that it plays at once when its turn comes. False when there is no such song,
     * and null when it can't tell.
     */
    suspend fun prepareWholePreview(wholePreviewPath: String): Boolean? =
        finds("${resolve(wholePreviewPath)}&prepare=buffer", timeoutSeconds = 60)

    /** Whether the server finds the whole song at [wholePreviewPath], without loading any of it. Null when it can't tell. */
    suspend fun findsWholePreview(wholePreviewPath: String): Boolean? =
        finds("${resolve(wholePreviewPath)}&prepare=resolve", timeoutSeconds = 15)

    /** Whether the server has something at [url], or null when it can't tell. A redirect isn't followed. */
    private suspend fun finds(url: String, timeoutSeconds: Long): Boolean? {
        val client = http.newBuilder().followRedirects(false).callTimeout(timeoutSeconds, TimeUnit.SECONDS).build()
        val request = Request.Builder().url(url).get().build()
        return try {
            val code = withContext(Dispatchers.IO) { client.newCall(request).executeAsync().use { it.code } }
            when (code) {
                in 200..399 -> true
                404 -> false
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        }
    }

    /**
     * [tracks] with the previews Aurral can't find taken off, checked a few at a time.
     * With [wholeSongs], for a server that plays those, one with no clip keeps its
     * preview when the whole song is found.
     */
    suspend fun withoutMissingPreviews(tracks: List<Track>, wholeSongs: Boolean = false): List<Track> = coroutineScope {
        val gate = Semaphore(6)
        tracks.map { track ->
            async {
                val preview = track.previewUrl
                if (track.streamPath != null || preview == null) return@async track
                val clip = gate.withPermit { previewExists(preview) }
                val whole = if (clip == false && wholeSongs) track.wholePreviewPath() else null
                val exists = if (whole == null) clip else wholeChecks.withPermit { findsWholePreview(whole) }
                if (exists == false) track.copy(previewUrl = null) else track
            }
        }.awaitAll()
    }

    suspend fun releaseGroup(mbid: String): ReleaseGroupDetails = get("artists/release-group/${urlSegment(mbid)}")

    suspend fun releaseGroupTracks(mbid: String): List<ReleaseGroupTrack> = get("artists/release-group/${urlSegment(mbid)}/tracks")

    // ------------------------------------------------------------ discover

    suspend fun discover(): Discovery = get("discover", mapOf("limit" to 40))

    suspend fun madeForYou(): MadeForYou = get("discover/playlists/made-for-you")

    /**
     * A page of the playlists Aurral makes itself, for a server with `nativePlaylists`: the
     * first, or that of a [category], such as `moods` or a topic's id. With a [section], all
     * of that one row. They don't need Deezer, which [browseShelf] does. Empty when the
     * server can't reach its catalogue.
     */
    suspend fun explorePage(category: String? = null, section: String? = null): ExplorePage {
        val page = get<ExplorePage?>("discover/playlists/explore", mapOf("category" to category, "section" to section)) ?: return ExplorePage()
        return page.copy(
            sections = page.sections.distinctBy { it.id }.map { row -> row.copy(playlists = row.playlists.distinctBy { it.provider to it.id }) },
            genres = page.genres.distinctBy { it.id },
            moods = page.moods.distinctBy { it.id },
            decades = page.decades.distinctBy { it.id },
        )
    }

    /** The playlists Aurral makes itself that suit the listener, for a server with `nativePlaylists`. */
    suspend fun aurralPicks(): BrowseShelf =
        get("discover/playlists", mapOf("scope" to "featured", "catalog" to "aurral"))

    suspend fun browseShelf(featured: Boolean = false): BrowseShelf =
        get("discover/playlists", mapOf("scope" to if (featured) "featured" else null))

    suspend fun browsePlaylist(provider: String, id: String): BrowsePlaylist =
        get("discover/playlists/${urlSegment(provider)}/${urlSegment(id)}")

    suspend fun saveBrowsePlaylist(provider: String, id: String): BrowseSaveResponse =
        decode(call("POST", "discover/playlists/${urlSegment(provider)}/${urlSegment(id)}/library"))

    // ------------------------------------------------------------ playlists

    suspend fun playlists(): PlaylistsStatus = get("playlists/status")

    suspend fun playlistJobs(playlistId: String): List<PlaylistJob> = get("playlists/jobs/${urlSegment(playlistId)}")

    /** Makes a playlist holding [tracks], which may be none, and gives its id. Aurral fetches songs it doesn't have. */
    suspend fun createPlaylist(name: String, tracks: List<Track> = emptyList()): String =
        send<JsonObject, PlaylistEdit>(
            "POST",
            "playlists/static-playlists",
            buildJsonObject {
                put("name", name.trim())
                put("tracks", playlistTracks(tracks))
            },
        ).playlistId

    suspend fun addToPlaylist(playlistId: String, tracks: List<Track>) {
        call(
            "POST",
            "playlists/static-playlists/${urlSegment(playlistId)}/tracks",
            body = buildJsonObject { put("tracks", playlistTracks(tracks)) }.toString(),
        )
    }

    /** Takes a song, by its [PlaylistJob.id], out of a playlist. The file stays in the Library. */
    suspend fun removeFromPlaylist(playlistId: String, jobId: String) {
        call("DELETE", "playlists/static-playlists/${urlSegment(playlistId)}/tracks/${urlSegment(jobId)}")
    }

    /** Puts a playlist's songs in the order of [jobIds], which must name them all. */
    suspend fun reorderPlaylist(playlistId: String, jobIds: List<String>) {
        call(
            "PUT",
            "playlists/static-playlists/${urlSegment(playlistId)}/track-order",
            body = buildJsonObject { put("jobIds", buildJsonArray { jobIds.forEach { add(JsonPrimitive(it)) } }) }.toString(),
        )
    }

    suspend fun renamePlaylist(playlistId: String, name: String) {
        call("PUT", "playlists/static-playlists/${urlSegment(playlistId)}", body = buildJsonObject { put("name", name.trim()) }.toString())
    }

    /** Deletes a playlist. Its songs' files stay. */
    suspend fun deletePlaylist(playlistId: String) {
        call("DELETE", "playlists/static-playlists/${urlSegment(playlistId)}")
    }

    /** Songs as the playlist routes take them. The Library ids have Aurral use the very file, not search for the song. */
    private fun playlistTracks(tracks: List<Track>) = buildJsonArray {
        tracks.forEach { track ->
            add(
                buildJsonObject {
                    put("trackName", track.title)
                    put("artistName", track.artist)
                    track.album?.let { put("albumName", it) }
                    track.artistMbid?.let { put("artistMbid", it) }
                    track.albumMbid?.let { put("albumMbid", it) }
                    track.trackMbid?.let { put("trackMbid", it) }
                    track.durationMs?.let { put("durationMs", it) }
                    track.libraryTrackId?.let { put("libraryTrackId", it) }
                    track.libraryAlbumId?.let { put("libraryAlbumId", it) }
                },
            )
        }
    }

    suspend fun runFlow(flowId: String) {
        call("POST", "playlists/start/${urlSegment(flowId)}")
    }

    fun flowArtworkPath(playlistId: String, revision: Long?): String =
        "/api/playlists/artwork/${urlSegment(playlistId)}" + (revision?.let { "?v=$it" } ?: "")

    // ------------------------------------------------------------ settings

    suspend fun listeningHistory(): ListenHistory = get("users/me/listening-history")

    /** Changes only the services named; a blank value clears that one. */
    suspend fun updateListeningHistory(changes: Map<String, String?>): ListenHistory = send(
        "PATCH",
        "users/me/listening-history",
        buildJsonObject { changes.forEach { (service, value) -> put(service, value?.trim()?.ifBlank { null }) } },
    )

    suspend fun scrobbleStatus(): ScrobbleStatus = get("scrobbling/status")

    /** [service] is `listenbrainz` or `koito`. */
    suspend fun linkScrobbler(service: String, token: String): ScrobbleLink =
        decode(callWithSecret("PUT", "scrobbling/${urlSegment(service)}/link", buildJsonObject { put("token", token.trim()) }))

    suspend fun unlinkScrobbler(service: String) {
        call("DELETE", "scrobbling/${urlSegment(service)}/link")
    }

    suspend fun changePassword(currentPassword: String, newPassword: String) {
        callWithSecret(
            "POST",
            "users/me/password",
            buildJsonObject {
                put("currentPassword", currentPassword)
                put("newPassword", newPassword)
            },
        )
    }

    suspend fun discoverLayout(): List<DiscoverLayoutEntry> =
        normalizeDiscoverLayout(get<DiscoverLayoutResponse>("users/me/discover-layout").layout)

    suspend fun saveDiscoverLayout(layout: List<DiscoverLayoutEntry>): List<DiscoverLayoutEntry> =
        normalizeDiscoverLayout(
            decode<DiscoverLayoutResponse>(
                call(
                    "PATCH",
                    "users/me/discover-layout",
                    body = AurralJson.encodeToString(DiscoverLayoutResponse.serializer(), DiscoverLayoutResponse(layout)),
                ),
            ).layout ?: layout,
        )

    /** Admins only. A quick scan reads new and changed files; a full scan reads every file again. */
    suspend fun scanLibrary(full: Boolean): LibraryScanJob =
        send("POST", "library/refresh", buildJsonObject { put("mode", if (full) "full" else "quick") })

    private val noRedirects: OkHttpClient by lazy { http.newBuilder().followRedirects(false).build() }

    /**
     * A stream's integrated loudness in LUFS, from the `X-Aurral-Loudness`
     * header of a HEAD request. Null when Aurral has no measurement or the
     * request fails. The first ask can wait while Aurral reads the file.
     */
    suspend fun streamLoudness(streamPath: String): Double? {
        val url = resolve(streamPath) ?: return null
        val request = Request.Builder().url(url).head().build()
        return try {
            withContext(Dispatchers.IO) {
                noRedirects.newCall(request).executeAsync().use { response ->
                    if (!response.isSuccessful) null
                    else response.header("X-Aurral-Loudness")?.toDoubleOrNull()?.takeIf { it.isFinite() }
                }
            }
        } catch (e: IOException) {
            null
        }
    }

    // ------------------------------------------------------------ search

    suspend fun searchLibrary(query: String, limit: Int = 30): LibrarySearch =
        get("search/library", mapOf("q" to query, "limit" to limit.coerceIn(1, 30)))

    suspend fun searchCatalog(query: String, limit: Int = 30): CatalogSearch =
        get("search/unified", mapOf("q" to query, "limit" to limit))

    /** Songs from MusicBrainz too, which is slower. For a server with `musicbrainzSearchFallback`. */
    suspend fun searchWiderSongs(query: String): List<CatalogTrack> =
        get<CatalogSearch>("search/unified", mapOf("q" to query, "limit" to 30, "musicbrainz" to "tracks")).tracks

    // ------------------------------------------------------------ player

    suspend fun lyrics(track: Track): Lyrics? {
        val result = get<LyricsResponse>(
            "lyrics",
            mapOf(
                "artist" to track.artist,
                "title" to track.title,
                "album" to track.album,
                "durationMs" to track.durationMs,
                "libraryAlbumId" to track.libraryTrackId?.let { track.libraryAlbumId },
                "libraryTrackId" to track.libraryAlbumId?.let { track.libraryTrackId },
            ),
        )
        return result.lyrics?.takeIf { it.lines.isNotEmpty() }
    }

    suspend fun playQueue(): PlayQueue? = get<PlayQueueResponse>("play-queue").queue

    /** Saves the queue for other devices. Only Library and playlist stream paths are kept. */
    suspend fun savePlayQueue(streamPaths: List<String>, current: Int, positionMs: Long, device: String) {
        call(
            "PUT",
            "play-queue",
            body = buildJsonObject {
                put("streamPaths", buildJsonArray { streamPaths.take(1000).forEach { add(JsonPrimitive(it)) } })
                put("current", current.coerceAtLeast(0))
                put("positionMs", positionMs.coerceAtLeast(0))
                put("device", device.take(100))
            }.toString(),
        )
    }

    suspend fun recordPlay(track: Track, playedAt: Long, source: String) {
        call("POST", "play-events", body = playBody(track) {
            put("durationMs", track.durationMs)
            put("playedAt", playedAt)
            put("source", source)
        }.toString())
    }

    suspend fun nowPlaying(track: Track, durationMs: Long?) {
        val streamPath = track.streamPath ?: return
        call("POST", "play-events/now-playing", timeoutMs = 10_000, body = playBody(track) {
            put("durationMs", durationMs)
            put("streamPath", streamPath)
        }.toString())
    }

    private fun playBody(track: Track, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("trackId", track.libraryTrackId ?: track.key.substringAfter(':'))
        put("title", track.title)
        put("artist", track.artist)
        put("album", track.album)
        // Radio, shuffle and song lists don't say the album's MusicBrainz id, and a play
        // of no known album never shows in Recently played.
        put("albumId", track.playedFromAlbumId)
        put("artistMbid", track.artistMbid)
        put("albumMbid", track.albumMbid)
        put("trackMbid", track.trackMbid)
        extra()
    }

    // ------------------------------------------------------------ activity

    suspend fun activity(view: String = "queue", limit: Int = 50): ActivityPage =
        get("requests/page", mapOf("view" to view, "limit" to limit))

    /** Cancels one song's download; for a failed request, stops Aurral retrying it. */
    suspend fun cancelJob(jobId: String) {
        call("POST", "playlists/jobs/${urlSegment(jobId)}/cancel")
    }

    /** Has Aurral look again for a song whose download failed or was cancelled. */
    suspend fun retryJob(jobId: String) {
        call("POST", "playlists/jobs/${urlSegment(jobId)}/retry")
    }

    /** Cancels every download still running for a Library album. */
    suspend fun cancelAlbum(albumId: String) {
        call("POST", "library/albums/${urlSegment(albumId)}/cancel")
    }

    /** Cancels every queued download the signed-in user may cancel. */
    suspend fun cancelAllDownloads() {
        call("POST", "playlists/jobs/cancel")
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /**
         * Finds Aurral at an address someone typed, trying each likely origin
         * in turn. Throws an [ApiException] that says what went wrong when no
         * candidate answers as an Aurral server this app supports.
         */
        suspend fun probe(http: OkHttpClient, input: String, headers: Map<String, String> = emptyMap()): ServerProbe {
            val candidates = ServerAddress.candidates(input)
            if (candidates.isEmpty()) throw ApiException(0, "Enter your server's address, like 192.168.1.20:3001.")
            // A typo, such as a letter in the port, leaves nothing to connect to.
            if (candidates.any { "$it/api/".toHttpUrlOrNull() == null }) {
                throw ApiException(0, "That address doesn't look right. Check it for typos; it should look like 192.168.1.20:3001 or aurral.example.com.")
            }
            val client = http.withProxyHeaders(candidates, headers)
            var lastError: ApiException? = null
            for (candidate in candidates) {
                var serverUrl = candidate
                val bootstrap = try {
                    AurralApi(client, candidate).bootstrap { serverUrl = ServerAddress.afterRedirect(candidate, it) }
                } catch (e: ApiException) {
                    lastError = e
                    continue
                }
                if (bootstrap.status.isEmpty() && bootstrap.api == null) {
                    lastError = ApiException(200, "Something answered at $candidate, but it isn't Aurral.")
                    continue
                }
                val version = bootstrap.api?.version ?: 0
                if (version != SUPPORTED_API_VERSION) {
                    throw ApiException(
                        200,
                        if (version < SUPPORTED_API_VERSION) "This server runs an older Aurral. Update it to 3.0 or newer."
                        else "This server runs a newer Aurral than this app supports. Update the app.",
                    )
                }
                if (bootstrap.onboardingRequired) {
                    throw ApiException(200, "Finish setting up Aurral in a web browser first, then connect again.")
                }
                return ServerProbe(serverUrl, bootstrap)
            }
            val failure = lastError ?: ApiException(0, "Can't reach the server.")
            // A public address is tried over https only; say how to choose http.
            if (failure.status == 0 && candidates.none { it.startsWith("http://") }) {
                throw ApiException(0, failure.message + " If it serves only plain http, type http:// before the address.")
            }
            throw failure
        }
    }
}

/** A radio seed artist. Any one field is enough for Aurral to find them. */
data class RadioArtist(val id: String? = null, val mbid: String? = null, val name: String? = null)

