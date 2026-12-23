package com.aurral.tv.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/*
 * Aurral's remote playback between the account's open players: Pocket and the
 * web player list this TV, show what it plays and work it. The shapes follow
 * Aurral's lib/playerConnect.ts. The server checks every message against them
 * and drops one that doesn't fit without an answer.
 */

const val PLAYER_CONNECT_VERSION = 1
const val PLAYER_CONNECT_CHANNEL = "player-connect"

/** The most songs a queue may carry. */
const val MAX_CONNECT_QUEUE = 1000

/** Aurral drops a socket message longer than 128 KiB; the rest of a message fits in what this leaves. */
const val CONNECT_QUEUE_BUDGET = 120 * 1024

/** Songs kept before the current one in a part of a queue, for Previous. */
private const val KEPT_BEHIND = 20

private const val MAX_TEXT = 300
private const val MAX_PATH = 1000
private const val MAX_ID = 128
private const val MAX_FAVORITE_ID = 1000
private const val MAX_MBID = 64

/**
 * Unlike [AurralJson], sends nulls: Aurral refuses a message that leaves out
 * a field it allows to be null.
 */
internal val ConnectJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
    encodeDefaults = true
}

/** Where a queue or song came from, as the web player shows it. */
@Serializable
data class ConnectSource(
    val type: String = "",
    @Serializable(FlexibleIdSerializer::class) val id: String = "",
    val label: String = "",
) {
    companion object {
        /** What Autoplay added, as Aurral's players mark it. */
        val AUTOPLAY = ConnectSource("autoplay", "autoplay", "Autoplay")
    }
}

/**
 * A song in another player's terms. [src] and [artwork] are the server's own
 * paths, never with a session token: each player adds its own.
 */
@Serializable
data class ConnectTrack(
    val entryId: String = "",
    @Serializable(FlexibleIdSerializer::class) val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val src: String = "",
    val artwork: String? = null,
    val streamFormat: String? = null,
    val durationMs: Double? = null,
    val isPreview: Boolean = false,
    val recordHistory: Boolean = false,
    val artistMbid: String? = null,
    val albumMbid: String? = null,
    val trackMbid: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryTrackId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryAlbumId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryArtistId: String? = null,
    val favoriteId: String? = null,
    val queueSource: ConnectSource? = null,
)

/** A queue moving between players. [playbackOrder] indexes [queue]; [currentIndex] indexes [playbackOrder]. */
@Serializable
data class ConnectTransfer(
    val queue: List<ConnectTrack> = emptyList(),
    val playbackOrder: List<Int> = emptyList(),
    val currentIndex: Int = -1,
    /** In seconds. */
    val position: Double = 0.0,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: String = "off",
    val source: ConnectSource? = null,
    /** Plays on arrival, rather than waiting paused. */
    val autoplay: Boolean = false,
)

/** What this player is doing, without its queue. Positions are in seconds. */
@Serializable
data class ConnectState(
    val revision: Long,
    val windowStart: Int,
    val currentIndex: Int,
    val currentTrack: ConnectTrack?,
    val isPlaying: Boolean,
    val isStarting: Boolean,
    val isLoading: Boolean,
    val position: Double,
    val duration: Double,
    val isShuffleEnabled: Boolean,
    val repeatMode: String,
    val autoplayEnabled: Boolean,
    val playbackError: String?,
    val volume: Double = 1.0,
    val muted: Boolean = false,
    // The TV's own remote sets its volume.
    val canSetVolume: Boolean = false,
    val outputLabel: String? = null,
)

/** What another player asks this one to do: [type] says what, and which of the rest it carries. */
@Serializable
data class ConnectCommand(
    val type: String = "",
    val position: Double? = null,
    val enabled: Boolean = false,
    val playbackIndex: Int = -1,
    /** The queue revision the asker saw; a queue that moved on since turns the command down. */
    val revision: Long? = null,
    val entryId: String = "",
    val entryIds: List<String> = emptyList(),
    val undoToken: String = "",
    val expectedRevision: Long? = null,
    val tracks: List<ConnectTrack> = emptyList(),
    @Serializable(NullableFlexibleIdSerializer::class) val startTrackId: String? = null,
    val shuffle: Boolean = false,
    val seed: JsonObject = JsonObject(emptyMap()),
    val first: ConnectTrack? = null,
    val spec: JsonObject = JsonObject(emptyMap()),
    val initialTracks: List<ConnectTrack> = emptyList(),
    val snapshot: ConnectTransfer? = null,
)

/** How a command went. */
data class ConnectOutcome(
    val ok: Boolean,
    val error: String? = null,
    val result: String? = null,
    val revision: Long? = null,
    val undoToken: String? = null,
    val snapshot: JsonObject? = null,
) {
    companion object {
        val OK = ConnectOutcome(true)
        /** Pocket and the web player know this one by its words, and refresh instead of complaining. */
        val STALE = ConnectOutcome(false, "Queue changed on target device")
        val NOTHING_TO_PLAY = ConnectOutcome(false, "Nothing here can play on this device")
        val VOLUME_FIXED = ConnectOutcome(false, "This device's volume is set on the device itself")
        fun failed(error: String) = ConnectOutcome(false, error)
    }
}

/** One of the account's players, as the server lists them. [kind] is `desktop`, `mobile` or `web`. */
@Serializable
data class ConnectDevice(val clientId: String, val name: String = "", val kind: String = "")

/** What the server sends a player that others can act on. */
sealed interface ConnectMessage {
    /** Another player started controlling this one and wants its whole state. */
    data object StateRequest : ConnectMessage

    /** Everyone's players, sent again whenever one joins, leaves or changes. */
    data class Roster(val devices: List<ConnectDevice>) : ConnectMessage

    data class Command(val requestId: String, val fromClientId: String, val command: ConnectCommand) : ConnectMessage
}

/** A queued song ready to send, encoded once however often its queue goes out. */
class QueuedTrack(val track: ConnectTrack) {
    val json: JsonObject = ConnectJson.encodeToJsonElement(track).jsonObject

    /** Its share of a message: itself, a comma, and its place in the play order. */
    val bytes: Int = json.toString().encodeToByteArray().size + 6
}

/** The messages this player sends. */
object ConnectMessages {
    fun subscribe(): String = buildJsonObject {
        put("type", "subscribe")
        put("channels", buildJsonArray { add(JsonPrimitive(PLAYER_CONNECT_CHANNEL)) })
    }.toString()

    /** Joins the account's players. [writerId] names this TV for good; [name] is what the others show. */
    fun hello(writerId: String, name: String): String = buildJsonObject {
        put("type", "player_hello")
        put("version", PLAYER_CONNECT_VERSION)
        put("writerId", writerId.take(MAX_ID))
        put("name", name.take(80))
        // Aurral has no kind for a TV; this is the nearest it takes.
        put("kind", "desktop")
        put("canSetVolume", false)
        put("outputLabel", null as String?)
    }.toString()

    /**
     * [state], with the part of the queue it counts in when [queue] is given:
     * the songs in their own order, and [order], the one they play in.
     */
    fun state(state: ConnectState, queue: List<QueuedTrack>? = null, order: List<Int> = emptyList()): String {
        val fields = ConnectJson.encodeToJsonElement(state).jsonObject.toMutableMap()
        fields["queueIncluded"] = JsonPrimitive(queue != null)
        if (queue != null) {
            fields["queue"] = JsonArray(queue.map { it.json })
            fields["playbackOrder"] = JsonArray(order.map(::JsonPrimitive))
        }
        return buildJsonObject {
            put("type", "player_state")
            put("state", JsonObject(fields))
        }.toString()
    }

    fun transfer(
        queue: List<QueuedTrack>,
        order: List<Int>,
        currentIndex: Int,
        position: Double,
        shuffled: Boolean,
        repeatMode: String,
        playing: Boolean,
    ): JsonObject = JsonObject(
        ConnectJson.encodeToJsonElement(
            ConnectTransfer(
                playbackOrder = order,
                currentIndex = currentIndex,
                position = position,
                isShuffleEnabled = shuffled,
                repeatMode = repeatMode,
                autoplay = playing,
            ),
        ).jsonObject + ("queue" to JsonArray(queue.map { it.json })),
    )

    fun result(command: ConnectMessage.Command, outcome: ConnectOutcome): String = buildJsonObject {
        put("type", "player_command_result")
        put("requestId", command.requestId)
        put("toClientId", command.fromClientId)
        put("ok", outcome.ok)
        // These may be left out but not null.
        outcome.error?.let { put("error", it.take(MAX_TEXT)) }
        outcome.result?.let { put("result", it) }
        outcome.revision?.let { put("revision", it) }
        outcome.undoToken?.let { put("undoToken", it) }
        outcome.snapshot?.let { put("snapshot", it) }
    }.toString()

    /** Reads a message from the `player-connect` channel; null for one this player has no use for. */
    fun read(message: JsonObject): ConnectMessage? {
        fun text(name: String) = (message[name] as? JsonPrimitive)?.content.orEmpty()
        if (text("channel") != PLAYER_CONNECT_CHANNEL) return null
        return when (text("type")) {
            "player_state_request" -> ConnectMessage.StateRequest
            "player_roster" -> ConnectMessage.Roster(
                (message["devices"] as? JsonArray).orEmpty().mapNotNull { device ->
                    runCatching { ConnectJson.decodeFromJsonElement<ConnectDevice>(device) }.getOrNull()
                },
            )
            "player_command" -> ConnectMessage.Command(
                requestId = text("requestId"),
                fromClientId = text("fromClientId"),
                // One this version can't read still gets an answer, that it isn't supported.
                command = runCatching { ConnectJson.decodeFromJsonElement<ConnectCommand>(message.getValue("command")) }
                    .getOrDefault(ConnectCommand()),
            )
            else -> null
        }
    }
}

/**
 * The part of a queue around [current] that fits in a message, by each song's
 * size in [bytes]: some songs before it, then as many after as there is room for.
 */
fun queueWindow(bytes: List<Int>, current: Int, budget: Int = CONNECT_QUEUE_BUDGET, most: Int = MAX_CONNECT_QUEUE): IntRange {
    if (current !in bytes.indices) return IntRange.EMPTY
    var first = current
    var last = current
    var used = bytes[current]
    fun takes(index: Int) = index in bytes.indices && last - first + 1 < most && used + bytes[index] <= budget
    while (current - first < KEPT_BEHIND && takes(first - 1)) used += bytes[--first]
    while (takes(last + 1)) used += bytes[++last]
    // Near the end of the queue, the room left goes to what came before.
    if (last == bytes.lastIndex) while (takes(first - 1)) used += bytes[--first]
    return first..last
}

/**
 * [upcoming] with [reordered], some or all of it, in its new order in the
 * places it held. Null when [reordered] names something that isn't upcoming.
 */
fun mergeReordered(upcoming: List<String>, reordered: List<String>): List<String>? {
    if (reordered.isEmpty()) return if (upcoming.isEmpty()) emptyList() else null
    val moved = reordered.toSet()
    if (moved.size != reordered.size || !upcoming.toSet().containsAll(moved)) return null
    val next = reordered.iterator()
    return upcoming.map { if (it in moved) next.next() else it }
}

// ---------------------------------------------------------------- songs

private val LIBRARY_STREAM = Regex("^/library/(?:file-|canonical-)?stream/([^/?#]+)/([^/?#]+)")
private val PLAYLIST_STREAM = Regex("^/playlists/stream/([^/?#]+)")

/** What another player's own stream asked for that this TV decides, or carries elsewhere. */
private val OWN_PARAMS = setOf("token", "format", "maxBitRate")

private fun withoutOwnParams(path: String): String {
    val query = path.substringAfter('?', "")
    if (query.isEmpty()) return path.substringBefore('?')
    val kept = query.split('&').filter { it.isNotEmpty() && it.substringBefore('=') !in OWN_PARAMS }
    return path.substringBefore('?') + if (kept.isEmpty()) "" else kept.joinToString("&", prefix = "?")
}

/**
 * A path another player sent, relative to `/api` as streams are. Null for
 * another host's address, which this TV won't fetch for it.
 */
private fun apiPath(raw: String): String? {
    if (!raw.startsWith("/") || raw.startsWith("//") || '\\' in raw) return null
    if (".." in raw.substringBefore('?').split('/')) return null
    return withoutOwnParams(if (raw.startsWith("/api/")) raw.removePrefix("/api") else raw)
}

private fun String?.within(limit: Int): String? = takeIf { it != null && it.isNotEmpty() && it.length <= limit }

/** This song as another player takes it, as the queue entry [entryId]. */
fun Track.toConnect(entryId: String, fromAutoplay: Boolean = false): ConnectTrack {
    val src = streamPath?.let { "/api$it" } ?: previewUrl.orEmpty()
    return ConnectTrack(
        entryId = entryId,
        // The prefix is this app's own; the others know a song by its bare id.
        id = key.removePrefix("lib:").removePrefix("job:").removePrefix("clip:").take(MAX_ID),
        title = title.take(MAX_TEXT),
        artist = artist.take(MAX_TEXT),
        album = album.orEmpty().take(MAX_TEXT),
        // One too long to send still shows, it just can't move to another player.
        src = src.within(MAX_PATH).orEmpty(),
        artwork = artworkUrl.within(MAX_PATH),
        streamFormat = format?.lowercase().let { if (it == "alac") "m4a" else it }.within(32),
        durationMs = durationMs?.toDouble(),
        isPreview = isPreview,
        recordHistory = !isPreview && reportPlays,
        artistMbid = artistMbid.within(MAX_MBID),
        albumMbid = albumMbid.within(MAX_MBID),
        trackMbid = trackMbid.within(MAX_MBID),
        libraryTrackId = libraryTrackId.within(MAX_ID),
        libraryAlbumId = libraryAlbumId.within(MAX_ID),
        libraryArtistId = libraryArtistId.within(MAX_ID),
        favoriteId = favoriteId.within(MAX_FAVORITE_ID),
        queueSource = if (fromAutoplay) ConnectSource.AUTOPLAY else null,
    )
}

/** Another player's song, to play here as this TV's user. Null for one that isn't on this server. */
fun ConnectTrack.toTrack(): Track? {
    val path = apiPath(src) ?: return null
    val library = LIBRARY_STREAM.find(path)
    val playlist = PLAYLIST_STREAM.find(path)
    val libraryId = library?.let { decodeSegment(it.groupValues[2]) }
    return Track(
        key = when {
            isPreview -> "clip:$id"
            libraryId != null -> "lib:$libraryId"
            playlist != null -> "job:${decodeSegment(playlist.groupValues[1])}"
            else -> "job:$id"
        },
        title = title.ifBlank { "Unknown track" },
        artist = artist.ifBlank { "Unknown artist" },
        album = album.ifBlank { null },
        streamPath = path.takeUnless { isPreview },
        // A clip isn't a stream, and its path starts at the server's root.
        previewUrl = "/api$path".takeIf { isPreview },
        artworkUrl = artwork?.takeIf { it.isNotBlank() },
        durationMs = durationMs?.toLong()?.takeIf { it > 0 },
        format = streamFormat,
        artistMbid = artistMbid,
        albumMbid = albumMbid,
        trackMbid = trackMbid,
        libraryTrackId = libraryTrackId ?: libraryId,
        libraryAlbumId = libraryAlbumId ?: library?.let { decodeSegment(it.groupValues[1]) },
        libraryArtistId = libraryArtistId,
        favoriteId = favoriteId,
        reportPlays = recordHistory && !isPreview,
    )
}

// ---------------------------------------------------------------- names

private val DEVICE_TAG = Regex("^(?:Aurral TV on )(.+) [0-9a-f]{4}$")

/**
 * The name this TV saves the queue and joins the account's players under. It
 * ends in [tag], four hex digits that tell two TVs of one name apart, in the
 * form Aurral's players know to leave the tag out of.
 */
fun connectWriterId(deviceName: String, tag: String): String = "Aurral TV on ${deviceName.take(80)} $tag"

/** A device's name as people know it, without this app's prefix and tag. */
fun deviceLabel(name: String): String = DEVICE_TAG.find(name)?.groupValues?.get(1) ?: name
