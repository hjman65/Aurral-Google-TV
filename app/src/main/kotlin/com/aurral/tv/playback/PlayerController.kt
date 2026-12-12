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
    var isBuffering by mutableStateOf(false)
        private set
    var queue by mutableStateOf<List<Track>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    /** Whether what is up next is shuffled. Turning it off puts it back in order. */
    var shuffled by mutableStateOf(false)
        private set

    // The queue's order before it was shuffled, as media ids, to put it back.
    private var unshuffledOrder: Map<String, Int> = emptyMap()
    var durationMs by mutableLongStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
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
        if (timeline) queue = (0 until c.mediaItemCount).mapNotNull { MediaItems.track(c.getMediaItemAt(it)) }
        current = MediaItems.track(c.currentMediaItem)
        index = c.currentMediaItemIndex
        isPlaying = c.isPlaying
        isBuffering = c.playbackState == Player.STATE_BUFFERING
        repeatMode = c.repeatMode
        durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: current?.durationMs ?: 0L
    }

    override fun onEvents(player: Player, events: Player.Events) {
        sync(timeline = events.contains(Player.EVENT_TIMELINE_CHANGED))
    }

    override fun onPlayerError(error: PlaybackException) {
        // A preview is a clip Aurral looks up on Deezer; not found means Deezer has none.
        val preview = MediaItems.track(controller?.currentMediaItem)?.isPreview == true
        val notFound = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode == 404
        this.error = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS if preview && notFound -> "No preview of this song was found."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server wouldn't send that song."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Lost the connection to the server."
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

    private fun items(tracks: List<Track>, fromRadio: Boolean = false): List<MediaItem> {
        val app = context.aurralApp
        val api = app.api.value
        val options = MediaItems.options(app)
        return tracks.filter { it.isPlayable }.map { MediaItems.build(it, api, options, fromRadio = fromRadio) }
    }

    /**
     * Replaces the queue with [tracks] and plays from [start]. Shuffle orders
     * them once, up front, so the queue shows what plays next.
     */
    fun play(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false, startPositionMs: Long = 0) {
        val c = controller ?: return
        val playable = tracks.filter { it.isPlayable }
        if (playable.isEmpty()) return
        val first = tracks.getOrNull(start)?.takeIf { it.isPlayable }
        val ordered = if (shuffle) playable.shuffled() else playable
        val startIndex = if (shuffle) 0 else first?.let { ordered.indexOf(it) }?.coerceAtLeast(0) ?: 0
        error = null
        c.shuffleModeEnabled = false
        shuffled = shuffle
        // A shuffled start can be put back in the order it was given in.
        unshuffledOrder = if (shuffle) orderOf(playable.map { it.key }) else emptyMap()
        c.setMediaItems(items(ordered), startIndex, startPositionMs)
        c.prepare()
        c.play()
    }

    /** Plays [tracks] after the current song. */
    fun playNext(tracks: List<Track>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(tracks)
        c.addMediaItems(c.currentMediaItemIndex + 1, items(tracks))
    }

    fun enqueue(tracks: List<Track>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(tracks)
        c.addMediaItems(items(tracks))
    }

    fun toggle() {
        val c = controller ?: return
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0)
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        controller?.takeIf { it.hasNextMediaItem() }?.seekToNextMediaItem()
    }

    /** Back to the start of the song, or to the previous one in its first seconds. */
    fun previous() {
        controller?.seekToPrevious()
    }

    fun skipTo(queueIndex: Int) {
        val c = controller ?: return
        if (queueIndex !in 0 until c.mediaItemCount) return
        c.seekTo(queueIndex, 0)
        c.play()
    }

    /** Jumps to [positionMs] in the current song and plays from there. */
    fun seekTo(positionMs: Long) {
        val c = controller ?: return
        val duration = c.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        c.seekTo(positionMs.coerceIn(0, duration))
        if (!c.isPlaying) c.play()
    }

    fun seekBy(deltaMs: Long) {
        val c = controller ?: return
        val duration = c.duration.takeIf { it != C.TIME_UNSET } ?: return
        c.seekTo((c.currentPosition + deltaMs).coerceIn(0, duration))
    }

    fun position(): Long = controller?.currentPosition ?: 0L

    /**
     * Turns shuffle on or off. On shuffles the songs after the current one, in
     * the queue itself so the queue shows what plays next. Off puts the songs
     * still to come back in the order they had; songs added since go last.
     */
    fun toggleShuffle() {
        val c = controller ?: return
        val from = c.currentMediaItemIndex + 1
        val upcoming = (from until c.mediaItemCount).map { c.getMediaItemAt(it) }
        if (!shuffled) {
            unshuffledOrder = orderOf((0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId })
            if (upcoming.size >= 2) c.replaceMediaItems(from, c.mediaItemCount, upcoming.shuffled())
            shuffled = true
        } else {
            val restored = upcoming.sortedBy { unshuffledOrder[it.mediaId] ?: Int.MAX_VALUE }
            if (upcoming.size >= 2) c.replaceMediaItems(from, c.mediaItemCount, restored)
            shuffled = false
        }
    }

    private fun orderOf(ids: List<String>): Map<String, Int> {
        val order = HashMap<String, Int>()
        ids.forEachIndexed { index, id -> order.putIfAbsent(id, index) }
        return order
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun removeAt(queueIndex: Int) {
        val c = controller ?: return
        if (queueIndex in 0 until c.mediaItemCount && queueIndex != c.currentMediaItemIndex) c.removeMediaItem(queueIndex)
    }

    fun stop() {
        controller?.run {
            stop()
            clearMediaItems()
        }
        shuffled = false
        unshuffledOrder = emptyMap()
    }
}

/** The playing position, read twice a second while the caller is on screen. */
@Composable
fun rememberPlaybackPosition(player: PlayerController): Long {
    var position by remember { mutableLongStateOf(player.position()) }
    LaunchedEffect(player.current?.key, player.isPlaying) {
        while (true) {
            position = player.position()
            delay(if (player.isPlaying) 500 else 1_000)
        }
    }
    return position
}
