package com.aurral.tv.playback

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aurral.tv.aurralApp
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.Track
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay

/**
 * The UI's handle on the playback service, as Compose state. Connects when
 * the activity starts and lets go when it stops; playback carries on in the
 * service either way.
 */
@Stable
class PlayerController(private val context: Context) : Player.Listener {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    var connected by mutableStateOf(false)
        private set
    var current by mutableStateOf<Track?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    /** Whether play was last asked for rather than pause, from here or a phone. Loading between songs doesn't change it. */
    var playRequested by mutableStateOf(false)
        private set
    /** Whether music is playing or loading to, rather than paused, stopped or at the end of the queue. */
    var underWay by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var queue by mutableStateOf<List<Track>>(emptyList())
        private set
    /** Names each entry of [queue], in step with it: a song queued twice has two. */
    var entryIds by mutableStateOf<List<String>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    /** Whether what is up next is shuffled. Turning it off puts it back in order. */
    val shuffled: Boolean get() = context.aurralApp.queueOrder.shuffled

    var durationMs by mutableLongStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Goes up at every jump within the queue or a song, wherever it was asked for. */
    var jumps by mutableIntStateOf(0)
        private set

    val hasQueue: Boolean get() = current != null

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val pending = MediaController.Builder(context, token).buildAsync()
        future = pending
        pending.addListener({
            val built = runCatching { pending.get() }.getOrNull() ?: return@addListener
            controller = built
            built.addListener(this)
            connected = true
            sync(timeline = true)
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        controller?.removeListener(this)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
        connected = false
    }

    private fun sync(timeline: Boolean) {
        val c = controller ?: return
        if (timeline) {
            val entries = c.items().mapNotNull { item -> MediaItems.track(item)?.let { MediaItems.entryId(item) to it } }
            entryIds = entries.map { it.first }
            queue = entries.map { it.second }
        }
        current = MediaItems.track(c.currentMediaItem)
        index = c.currentMediaItemIndex
        isPlaying = c.isPlaying
        playRequested = c.playWhenReady
        underWay = c.playWhenReady && (c.playbackState == Player.STATE_READY || c.playbackState == Player.STATE_BUFFERING)
        isBuffering = c.playbackState == Player.STATE_BUFFERING
        repeatMode = c.repeatMode
        durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: current?.durationMs ?: 0L
    }

    override fun onEvents(player: Player, events: Player.Events) {
        sync(timeline = events.contains(Player.EVENT_TIMELINE_CHANGED))
        if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) jumps += 1
        if (error == CONNECTION_LOST && player.playbackState == Player.STATE_READY) error = null
    }

    override fun onPlayerError(error: PlaybackException) {
        // A preview is a clip Aurral looks up on Deezer; not found means Deezer has none.
        val preview = MediaItems.track(controller?.currentMediaItem)?.isPreview == true
        val notFound = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode == 404
        this.error = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS if preview && notFound -> "No preview of this song was found."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server wouldn't send that song."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> CONNECTION_LOST
            else -> "Couldn't play that song."
        }
    }

    /** The audio the player is decoding for the current song, if it has started. */
    fun currentAudioFormat(): androidx.media3.common.Format? {
        val c = controller ?: return null
        for (group in c.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) if (group.isTrackSelected(i)) return group.getTrackFormat(i)
        }
        return null
    }

    /** Whether the current song streams as Aurral's FLAC copy, as after a codec the TV couldn't decode. */
    fun currentUsesFlacCopy(): Boolean = MediaItems.isFlacCopy(controller?.currentMediaItem)

    fun clearError() {
        error = null
    }

    /** The player, for something asked for on the TV itself: whoever was working it from a phone no longer is. */
    private fun take(): MediaController? {
        context.aurralApp.controlledFrom.value = null
        return controller
    }

    private fun items(tracks: List<Track>, fromRadio: Boolean = false): List<MediaItem> {
        val app = context.aurralApp
        val api = app.api.value
        val options = MediaItems.options(app)
        return tracks.filter { it.isPlayable }.map { MediaItems.build(it, api, options, fromRadio = fromRadio) }
    }

    /**
     * Replaces the queue with [tracks] and plays from [start]. Shuffle orders
     * them once, up front, so the queue shows what plays next.
     * [source] says what part of the Library the tracks are only a stretch of.
     */
    fun play(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false, startPositionMs: Long = 0, source: LibrarySource? = null) {
        val c = take() ?: return
        val playable = tracks.filter { it.isPlayable }
        if (playable.isEmpty()) return
        val first = tracks.getOrNull(start)?.takeIf { it.isPlayable }
        error = null
        val items = items(playable)
        val startIndex = if (shuffle) 0 else playable.indexOf(first).coerceAtLeast(0)
        context.aurralApp.queueOrder.play(c, items, if (shuffle) items.shuffled() else null, startIndex, startPositionMs, source = source)
    }

    /** Plays [tracks] after the current song. */
    fun playNext(tracks: List<Track>) {
        val c = take() ?: return
        if (c.mediaItemCount == 0) return play(tracks)
        c.addMediaItems(c.currentMediaItemIndex + 1, items(tracks))
    }

    fun enqueue(tracks: List<Track>) {
        val c = take() ?: return
        if (c.mediaItemCount == 0) return play(tracks)
        c.addMediaItems(items(tracks))
    }

    fun toggle() {
        val c = take() ?: return
        // Waiting for the server counts as playing, as its button shows.
        if (c.isPlaying || context.aurralApp.waitingForServer.value) c.pause() else c.playOn()
    }

    fun next() {
        take()?.takeIf { it.hasNextMediaItem() }?.seekToNextMediaItem()
    }

    /** Back to the start of the song, or to the previous one in its first seconds. */
    fun previous() {
        take()?.seekToPrevious()
    }

    fun skipTo(queueIndex: Int) {
        val c = take() ?: return
        if (queueIndex !in 0 until c.mediaItemCount) return
        c.seekTo(queueIndex, 0)
        c.play()
    }

    /** Jumps to [positionMs] in the current song and plays from there. */
    fun seekTo(positionMs: Long) {
        val c = take() ?: return
        val duration = c.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        c.seekTo(positionMs.coerceIn(0, duration))
        if (!c.isPlaying) c.play()
    }

    /** Moves to [positionMs] in the current song, which stays paused if it was. */
    fun moveTo(positionMs: Long) {
        take()?.seekTo(positionMs.coerceAtLeast(0))
    }

    /** Whether the song can be moved within: not before it has loaded, nor in a stream that only runs forward. */
    val canMove: Boolean get() = controller?.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) == true

    fun position(): Long = controller?.currentPosition ?: 0L

    /**
     * Turns shuffle on or off. On shuffles the songs after the current one, in
     * the queue itself so the queue shows what plays next. Off puts the songs
     * still to come back in the order they had; songs added since go last.
     */
    fun toggleShuffle() {
        val c = take() ?: return
        context.aurralApp.shuffleQueue(!shuffled) { c }
    }

    fun cycleRepeat() {
        take()?.cycleRepeat()
    }

    fun removeAt(queueIndex: Int) {
        val c = take() ?: return
        if (queueIndex in 0 until c.mediaItemCount && queueIndex != c.currentMediaItemIndex) c.removeMediaItem(queueIndex)
    }

    /** Takes every song [gone] picks out of the queue. When the one playing goes, the next plays. */
    fun removeSongs(gone: (Track) -> Boolean) {
        val c = controller ?: return
        for (at in c.mediaItemCount - 1 downTo 0) if (MediaItems.track(c.getMediaItemAt(at))?.let(gone) == true) c.removeMediaItem(at)
    }

    /** Moves an entry still to come to [to], which stays after the current song. */
    fun move(from: Int, to: Int) {
        val c = take() ?: return
        val upcoming = c.currentMediaItemIndex + 1 until c.mediaItemCount
        if (from != to && from in upcoming && to in upcoming) c.moveMediaItem(from, to)
    }

    /** Takes out everything after the current song, which plays on. */
    fun clearUpcoming() {
        take()?.replaceUpcoming(emptyList())
    }

    fun stop() {
        take()?.run {
            stop()
            clearMediaItems()
        }
        context.aurralApp.queueOrder.clear()
    }
}

private const val CONNECTION_LOST = "Lost the connection to the server."

/** The playing position, read twice a second while the caller is on screen. */
@Composable
fun rememberPlaybackPosition(player: PlayerController): Long {
    var position by remember { mutableLongStateOf(player.position()) }
    LaunchedEffect(player.current?.key, player.isPlaying, player.jumps) {
        while (true) {
            position = player.position()
            delay(if (player.isPlaying) 500 else 1_000)
        }
    }
    return position
}
