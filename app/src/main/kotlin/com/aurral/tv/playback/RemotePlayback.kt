package com.aurral.tv.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.aurral.tv.AurralTvApp
import com.aurral.tv.RemoteController
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.ConnectCommand
import com.aurral.tv.core.ConnectDevice
import com.aurral.tv.core.ConnectMessage
import com.aurral.tv.core.ConnectMessages
import com.aurral.tv.core.ConnectOutcome
import com.aurral.tv.core.ConnectState
import com.aurral.tv.core.ConnectTrack
import com.aurral.tv.core.ConnectTransfer
import com.aurral.tv.core.LIBRARY_QUEUE_PAGE
import com.aurral.tv.core.PlayerConnectSocket
import com.aurral.tv.core.QueuedTrack
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.isStretchOf
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.Track
import com.aurral.tv.core.mergeReordered
import com.aurral.tv.core.queueWindow
import com.aurral.tv.core.stretchSource
import com.aurral.tv.core.toConnect
import com.aurral.tv.core.toTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lets the signed-in user's other Aurral players, such as Pocket on a phone,
 * show and work what this TV plays. The TV is on their list for as long as
 * the playback service runs: while the app is open, and while music plays
 * behind other apps.
 */
class RemotePlayback(private val app: AurralTvApp, private var player: ExoPlayer) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var socket: PlayerConnectSocket? = null

    /** The queue as the others last knew it by [revision], which their commands name. */
    private var entryIds: List<String> = emptyList()
    private var revision = System.currentTimeMillis()

    /** Queued songs as they're sent, by entry id. */
    private var encoded: Map<String, QueuedTrack> = emptyMap()

    /** The part of the queue last sent; null until some was. */
    private var sent: Sent? = null

    /** Goes up as another queue starts, so a slow answer for an earlier one doesn't replace it. */
    private var plays = 0

    private val undos = LinkedHashMap<String, Undo>()

    /** The account's players by client id, and what forgets the one controlling this TV. */
    private var devices: Map<String, ConnectDevice> = emptyMap()
    private var forgetting: Job? = null

    private data class Sent(val revision: Long, val shuffled: Boolean, val window: IntRange)
    private class Undo(val revision: Long, val run: () -> Unit)

    /** Part of the queue: its songs in their own order, the order they play in, and the current one's place in that. */
    private class Part(val window: IntRange, val songs: List<QueuedTrack>, val order: List<Int>, val current: Int)

    fun start() {
        player.addListener(this)
        scope.launch {
            app.store.session
                .map { session -> session?.copy(user = null, features = emptyList(), serverVersion = null) }
                .distinctUntilChanged()
                .collectLatest { session ->
                    sent = null
                    undos.clear()
                    devices = emptyMap()
                    app.controlledFrom.value = null
                    if (session == null) return@collectLatest
                    lateinit var mine: PlayerConnectSocket
                    mine = PlayerConnectSocket(
                        app.http,
                        session,
                        onConnected = { scope.launch { if (socket === mine) join() } },
                        onMessage = { message -> scope.launch { if (socket === mine) receive(mine, message) } },
                    )
                    socket = mine
                    try {
                        mine.run()
                    } finally {
                        if (socket === mine) socket = null
                    }
                }
        }
        scope.launch { app.store.settings.map { it.autoplay }.distinctUntilChanged().collect { publish() } }
        // The wait can end without the player changing, as when another takes over in a crossfade.
        scope.launch { app.waitingForServer.collect { publish() } }
        scope.launch {
            // The others count the seconds themselves; this keeps them from drifting.
            while (isActive) {
                delay(5_000)
                if (player.isPlaying) publish()
            }
        }
    }

    fun stop() {
        player.removeListener(this)
        scope.cancel()
        app.controlledFrom.value = null
    }

    /** Shows and works [next] from now on. */
    fun moveTo(next: ExoPlayer) {
        player.removeListener(this)
        player = next
        next.addListener(this)
        publish()
    }

    override fun onEvents(player: Player, events: Player.Events) = publish()

    // ------------------------------------------------------------ telling the others

    private fun join() {
        sent = null
        socket?.send(ConnectMessages.hello(app.connectWriterId, app.deviceName))
        publish()
    }

    private fun receive(from: PlayerConnectSocket, message: ConnectMessage) {
        when (message) {
            ConnectMessage.StateRequest -> {
                sent = null
                publish()
            }
            is ConnectMessage.Roster -> {
                devices = message.devices.associateBy { it.clientId }
                // A phone that has left isn't controlling anything.
                app.controlledFrom.value = app.controlledFrom.value?.let { controller(it.clientId) }
            }
            is ConnectMessage.Command -> scope.launch {
                val outcome = try {
                    carryOut(message.command)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ConnectOutcome.failed("Command failed")
                }
                from.send(ConnectMessages.result(message, outcome))
                publish()
                // Exporting takes the music away from this TV.
                if (outcome.ok) controlledBy(message.fromClientId.takeIf { message.command.type != "export_snapshot" })
            }
        }
    }

    private fun controller(clientId: String): RemoteController? =
        devices[clientId]?.takeIf { it.name.isNotBlank() }?.let { RemoteController(clientId, it.name, it.kind == "mobile") }

    /**
     * Names who works this TV. Aurral doesn't say when a phone stops
     * controlling it, so one that has asked for nothing in a while is forgotten.
     */
    private fun controlledBy(clientId: String?) {
        forgetting?.cancel()
        app.controlledFrom.value = clientId?.let(::controller)
        forgetting = scope.launch {
            delay(CONTROLLED_FOR_MS)
            app.controlledFrom.value = null
        }
    }

    /** Notes a changed queue, so commands made for the one before are turned down. */
    private fun readQueue() {
        val items = player.items()
        val ids = items.map(MediaItems::entryId)
        if (ids == entryIds) return
        entryIds = ids
        revision += 1
        encoded = items.zip(ids).associate { (item, id) -> id to (encoded[id] ?: encode(item, id)) }
    }

    private fun encode(item: MediaItem, id: String): QueuedTrack {
        val track = MediaItems.track(item)
        return QueuedTrack(track?.toConnect(id, MediaItems.isFromRadio(item)) ?: ConnectTrack(entryId = id, id = id))
    }

    private fun publish() {
        val socket = socket ?: return
        readQueue()
        val index = if (entryIds.isEmpty()) -1 else player.currentMediaItemIndex
        val before = sent
        val stale = before == null || before.revision != revision || before.shuffled != app.queueOrder.shuffled ||
            (index >= 0 && (index !in before.window || (before.window.last - index < 5 && before.window.last < entryIds.lastIndex)))
        val part = if (stale) part() else null
        val window = part?.window ?: before?.window ?: IntRange.EMPTY
        val start = if (window.isEmpty()) 0 else window.first
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.toDouble()
            ?: entryIds.getOrNull(index)?.let { encoded[it] }?.track?.durationMs ?: 0.0
        // While it waits for the server the player has an error, but the TV carries on by itself.
        val waiting = app.waitingForServer.value
        val loading = waiting || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
        val state = ConnectState(
            revision = revision,
            windowStart = start,
            currentIndex = if (index < 0) -1 else index - start,
            currentTrack = entryIds.getOrNull(index)?.let { encoded[it]?.track },
            isPlaying = player.isPlaying,
            isStarting = loading,
            isLoading = loading,
            position = seconds(player.currentPosition),
            duration = duration / 1000,
            isShuffleEnabled = app.queueOrder.shuffled,
            repeatMode = repeatMode(),
            autoplayEnabled = app.store.settings.value.autoplay,
            playbackError = when {
                waiting -> "Waiting for your server."
                else -> player.playerError?.let { if (WaitForServer.isConnectionLost(it)) "Couldn't reach your server." else "Couldn't play that song." }
            },
        )
        val message = if (stale) ConnectMessages.state(state, part?.songs.orEmpty(), part?.order.orEmpty()) else ConnectMessages.state(state)
        if (socket.send(message) && stale) sent = Sent(revision, app.queueOrder.shuffled, window)
    }

    /** As much of the queue around the current song as fits in a message; null when it's empty. */
    private fun part(): Part? {
        readQueue()
        if (entryIds.isEmpty()) return null
        val songs = entryIds.map { encoded.getValue(it) }
        val index = player.currentMediaItemIndex
        val window = queueWindow(songs.map { it.bytes }, index)
        val played = player.items().subList(window.first, window.last + 1)
        val inOrder = app.queueOrder.unshuffled(played).map(MediaItems::entryId)
        val places = inOrder.withIndex().associate { (place, id) -> id to place }
        return Part(
            window = window,
            songs = inOrder.map { encoded.getValue(it) },
            order = played.map { places.getValue(MediaItems.entryId(it)) },
            current = index - window.first,
        )
    }

    private fun repeatMode(): String = when (player.repeatMode) {
        Player.REPEAT_MODE_ALL -> "all"
        Player.REPEAT_MODE_ONE -> "one"
        else -> "off"
    }

    private fun seconds(ms: Long): Double = ms.coerceAtLeast(0) / 1000.0

    // ------------------------------------------------------------ doing what they ask

    private val hasQueue: Boolean get() = player.mediaItemCount > 0

    private fun isStale(asked: Long?): Boolean {
        readQueue()
        return asked != null && asked != revision
    }

    private suspend fun carryOut(command: ConnectCommand): ConnectOutcome {
        when (command.type) {
            "toggle_play_pause", "play" -> {
                if (!hasQueue) return ConnectOutcome.NOTHING_TO_PLAY
                // A song still loading counts as playing, as its button shows.
                val playing = player.playWhenReady &&
                    (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
                // So does waiting for the server, though play asks it again at once.
                val pauses = command.type == "toggle_play_pause" && (playing || app.waitingForServer.value)
                if (pauses) player.pause() else if (!playing) player.playOn()
            }
            "pause" -> player.pause()
            "next" -> if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                recover()
            }
            "previous" -> {
                player.seekToPrevious()
                recover()
            }
            "seek" -> {
                val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
                player.seekTo(((command.position ?: 0.0) * 1000).toLong().coerceIn(0, duration))
            }
            "set_volume", "set_muted", "toggle_mute" -> return ConnectOutcome.VOLUME_FIXED
            "set_shuffle" -> app.shuffleQueue(command.enabled) { player }
            "toggle_shuffle" -> app.shuffleQueue(!app.queueOrder.shuffled) { player }
            "toggle_repeat" -> player.cycleRepeat()
            "set_autoplay" -> app.store.updateSettings { it.copy(autoplay = command.enabled) }
            "skip_to" -> {
                if (isStale(command.revision) || command.playbackIndex !in entryIds.indices) return ConnectOutcome.STALE
                player.seekTo(command.playbackIndex, 0)
                player.playOn()
            }
            "remove_entry" -> {
                if (isStale(command.revision)) return ConnectOutcome.STALE
                val index = entryIds.indexOf(command.entryId)
                // The playing song stays, as in Aurral's other players: skip it instead.
                if (index >= 0 && index != player.currentMediaItemIndex) player.removeMediaItem(index)
            }
            "reorder_upcoming" -> {
                if (isStale(command.revision)) return ConnectOutcome.STALE
                val upcoming = upcoming()
                val ids = mergeReordered(upcoming.map(MediaItems::entryId), command.entryIds) ?: return ConnectOutcome.STALE
                val byId = upcoming.associateBy(MediaItems::entryId)
                player.replaceUpcoming(ids.map(byId::getValue))
            }
            "clear_queue" -> return clearQueue(command)
            "clear_upcoming" -> return clearUpcoming(command)
            "undo_clear" -> {
                val undo = undos[command.undoToken]
                if (undo == null || isStale(undo.revision) || isStale(command.expectedRevision)) return ConnectOutcome.STALE
                undos.remove(command.undoToken)
                undo.run()
                readQueue()
                return ConnectOutcome(true, revision = revision)
            }
            "play_queue" -> {
                val songs = command.tracks.mapNotNull { it.toTrack() }
                val source = stretchSource(command.source, songs) { it in app.favorites }
                return playTracks(command.tracks, command.startTrackId, command.shuffle, source)
            }
            "queue_next" -> return add(command.tracks, player.currentMediaItemIndex + 1)
            "add_to_queue" -> {
                // Ahead of what Autoplay added, which only plays once the queue is done.
                val autoplay = upcoming().indexOfFirst(MediaItems::isFromRadio)
                return add(command.tracks, if (autoplay < 0) player.mediaItemCount else player.currentMediaItemIndex + 1 + autoplay)
            }
            "start_radio" -> return startRadio(command)
            "start_library_queue" -> return startLibraryQueue(command)
            "transfer_in" -> return arrive(command.snapshot)
            "export_snapshot" -> {
                val snapshot = part()?.let {
                    ConnectMessages.transfer(
                        queue = it.songs,
                        order = it.order,
                        currentIndex = it.current,
                        position = seconds(player.currentPosition),
                        shuffled = app.queueOrder.shuffled,
                        repeatMode = repeatMode(),
                        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED,
                    )
                }
                player.pause()
                return ConnectOutcome(true, snapshot = snapshot)
            }
            else -> return ConnectOutcome.failed("This TV can't do that yet")
        }
        return ConnectOutcome.OK
    }

    /** After an error the player waits to be prepared again. */
    private fun recover() {
        if (player.playbackState == Player.STATE_IDLE && hasQueue) player.prepare()
    }

    private fun upcoming(): List<MediaItem> = if (hasQueue) player.items().drop(player.currentMediaItemIndex + 1) else emptyList()

    private fun items(tracks: List<Track>): List<MediaItem> {
        val options = MediaItems.options(app)
        return tracks.filter { it.isPlayable }.map { MediaItems.build(it, app.api.value, options) }
    }

    /** Starts [items] with the one at [start], the rest after it, shuffled if asked. */
    private fun begin(items: List<MediaItem>, start: Int, shuffle: Boolean, source: LibrarySource? = null) {
        plays += 1
        if (!shuffle) return app.queueOrder.play(player, items, null, start, source = source)
        val first = items[start]
        app.queueOrder.play(player, items, listOf(first) + items.filter { it !== first }.shuffled(), 0, source = source)
    }

    private fun playTracks(tracks: List<ConnectTrack>, startId: String?, shuffle: Boolean, source: LibrarySource? = null): ConnectOutcome {
        val playable = tracks.mapNotNull { sent -> sent.toTrack()?.takeIf { it.isPlayable }?.let { sent.id to it } }
        if (playable.isEmpty()) return ConnectOutcome.NOTHING_TO_PLAY
        // Shuffle stays on until it's turned off, as in Aurral's other players.
        val shuffled = shuffle || app.queueOrder.shuffled
        val named = playable.indexOfFirst { (id, _) -> id == startId }
        val start = if (named >= 0) named else if (shuffled) playable.indices.random() else 0
        begin(items(playable.map { it.second }), start, shuffled, source)
        if (shuffled) app.drawFromSource { player }
        return ConnectOutcome.OK
    }

    private fun add(tracks: List<ConnectTrack>, at: Int): ConnectOutcome {
        val items = items(tracks.mapNotNull { it.toTrack() })
        if (items.isEmpty()) return ConnectOutcome.NOTHING_TO_PLAY
        if (!hasQueue) {
            begin(items, 0, shuffle = false)
            return ConnectOutcome(true, result = "started")
        }
        player.addMediaItems(at, items)
        return ConnectOutcome(true, result = "queued")
    }

    private fun clearQueue(command: ConnectCommand): ConnectOutcome {
        if (isStale(command.revision)) return ConnectOutcome.STALE
        val items = player.items()
        val original = if (app.queueOrder.shuffled) app.queueOrder.unshuffled(items) else null
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        plays += 1
        player.stop()
        player.clearMediaItems()
        app.queueOrder.clear()
        return undoable {
            if (items.isNotEmpty()) app.queueOrder.play(player, original ?: items, items.takeIf { original != null }, index, position, paused = true)
        }
    }

    /** Clears what's still to come, but for what Autoplay added. */
    private fun clearUpcoming(command: ConnectCommand): ConnectOutcome {
        if (isStale(command.revision)) return ConnectOutcome.STALE
        val upcoming = upcoming()
        player.replaceUpcoming(upcoming.filter(MediaItems::isFromRadio))
        return undoable { player.replaceUpcoming(upcoming) }
    }

    private fun undoable(run: () -> Unit): ConnectOutcome {
        readQueue()
        val token = "undo_$revision"
        undos[token] = Undo(revision, run)
        if (undos.size > 8) undos.remove(undos.keys.first())
        return ConnectOutcome(true, revision = revision, undoToken = token)
    }

    /** Whether nothing else has started, and nobody else has signed in, since [play] did. */
    private fun isCurrent(play: Int, api: AurralApi) = plays == play && app.api.value === api

    /** Radio from a song, album or artist, starting with the song itself if it's given. */
    private suspend fun startRadio(command: ConnectCommand): ConnectOutcome {
        val api = app.api.value ?: return ConnectOutcome.NOTHING_TO_PLAY
        val seed = command.seed
        val trackIds = seed.ids("trackIds")
        val albumIds = seed.ids("albumIds")
        val artists = (seed["artists"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
            RadioArtist(id = it.text("id"), mbid = it.text("mbid"), name = it.text("name"))
        }.filter { it.id != null || it.mbid != null || it.name != null }
        if (trackIds.isEmpty() && albumIds.isEmpty() && artists.isEmpty()) return ConnectOutcome.failed("Invalid radio seed")
        val first = command.first?.toTrack()?.takeIf { it.isPlayable }
        if (first != null) begin(items(listOf(first)), 0, shuffle = false) else plays += 1
        val play = plays
        val more = try {
            api.radio(trackIds, albumIds, artists, exclude = listOfNotNull(first?.libraryTrackId), limit = 50, newSongEvery = app.newSongEvery)
                .filter { it.isPlayable && it.key != first?.key }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (!isCurrent(play, api)) return ConnectOutcome.OK
        return when {
            first != null -> {
                // Autoplay may have got there first with its own.
                if (more.isNotEmpty()) player.replaceUpcoming(items(more))
                ConnectOutcome.OK
            }
            more.isEmpty() -> ConnectOutcome.failed("No similar music in the Library")
            else -> {
                begin(items(more), 0, shuffle = false)
                ConnectOutcome.OK
            }
        }
    }

    /**
     * A filtered part of the Library, such as every favorite. The web player
     * fetches it a page at a time as it plays; here the pages come at once.
     */
    private suspend fun startLibraryQueue(command: ConnectCommand): ConnectOutcome {
        val api = app.api.value ?: return ConnectOutcome.NOTHING_TO_PLAY
        val shuffle = command.shuffle || app.queueOrder.shuffled
        val partial = (command.spec["partial"] as? JsonPrimitive)?.content == "true"
        // What was sent, or fits here, may be only some of it: shuffle then draws from all of it.
        val source = LibrarySource(command.spec)
        if (command.first == null && command.initialTracks.isNotEmpty() && (!shuffle || !partial)) {
            return playTracks(command.initialTracks, command.startTrackId, shuffle, source.takeIf { partial })
        }
        plays += 1
        val play = plays
        val seen = LinkedHashSet<String>()
        var offset = command.spec.text("nextOffset")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val deadline = SystemClock.elapsedRealtime() + ANSWER_WITHIN_MS
        val first = command.first?.toTrack()?.takeIf { it.isPlayable }
        val tracks = ArrayList<Track>()
        first?.let { tracks += it; seen += it.key }
        while (tracks.size < LIBRARY_QUEUE_MOST) {
            val page = api.libraryQueue(command.spec, shuffle, offset, exclude = tracks.mapNotNull { it.libraryTrackId })
            tracks += page.tracks.map { it.toTrack() }.filter { it.isPlayable && seen.add(it.key) }
            offset += LIBRARY_QUEUE_PAGE
            // The asker gives up on an answer after a few seconds.
            if (!page.hasMore || page.tracks.isEmpty() || SystemClock.elapsedRealtime() > deadline) break
        }
        if (!isCurrent(play, api)) return ConnectOutcome.OK
        if (tracks.isEmpty()) return ConnectOutcome.NOTHING_TO_PLAY
        val items = items(tracks)
        plays += 1
        // Aurral has shuffled them already.
        app.queueOrder.play(player, items, items.takeIf { shuffle }, 0, source = source)
        return ConnectOutcome.OK
    }

    /** A queue moved here from another player, where it was and how it was playing. */
    private fun arrive(moved: ConnectTransfer?): ConnectOutcome {
        moved ?: return ConnectOutcome.NOTHING_TO_PLAY
        val options = MediaItems.options(app)
        val entries = moved.queue.map { sent ->
            sent.toTrack()?.takeIf { it.isPlayable }?.let {
                MediaItems.build(it, app.api.value, options, fromRadio = sent.queueSource?.type == "autoplay")
            }
        }
        val current = moved.playbackOrder.getOrNull(moved.currentIndex)?.let(entries::getOrNull)
            ?: return ConnectOutcome.NOTHING_TO_PLAY
        val played = moved.playbackOrder.distinct().mapNotNull(entries::getOrNull)
        // A phone's copy of this TV's own queue doesn't say it's only a stretch of the Library.
        val songs = played.mapNotNull { MediaItems.track(it)?.key }
        val source = app.queueOrder.source?.takeIf { isStretchOf(songs, player.items().mapNotNull { item -> MediaItems.track(item)?.key }) }
            ?: app.store.queueSourceOf(songs)
            ?: stretchSource(
                moved.source,
                moved.queue.filter { it.queueSource?.type != "autoplay" }.mapNotNull { it.toTrack() },
            ) { it in app.favorites }
        plays += 1
        player.repeatMode = when (moved.repeatMode) {
            "all" -> Player.REPEAT_MODE_ALL
            // Smart Repeat, which this app doesn't have, loops within the song.
            "one", "smart" -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        val start = played.indexOfFirst { it === current }
        val position = (moved.position * 1000).toLong().coerceAtLeast(0)
        if (moved.isShuffleEnabled) {
            app.queueOrder.play(player, entries.filterNotNull(), played, start, position, paused = !moved.autoplay, source = source)
        } else {
            app.queueOrder.play(player, played, null, start, position, paused = !moved.autoplay, source = source)
        }
        readQueue()
        return ConnectOutcome(true, revision = revision)
    }

    private fun JsonObject.text(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.ids(name: String): List<String> =
        (this[name] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { id -> id !is JsonNull }?.content }

    private companion object {
        /** A Library queue started from another player stops at this many songs. */
        const val LIBRARY_QUEUE_MOST = 500
        const val ANSWER_WITHIN_MS = 4_000L
        const val CONTROLLED_FOR_MS = 10 * 60_000L
    }
}
