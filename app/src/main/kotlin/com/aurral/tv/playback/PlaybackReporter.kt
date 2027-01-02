package com.aurral.tv.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.HeldPlay
import com.aurral.tv.core.NewSongs
import com.aurral.tv.core.PlayTracker
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.core.isWholeOnly
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Tells Aurral what the TV plays, the way its other apps do:
 * - a play once half the song or four minutes has been heard, for history,
 *   Wrapped, mixes and the scrobblers the account linked;
 * - now playing, for friends and scrobblers;
 * - the queue, so another device can pick up where the TV left off.
 * It also keeps the music going with radio from the Library when the queue
 * runs out, if Autoplay is on.
 */
class PlaybackReporter(private val app: AurralTvApp, private var player: ExoPlayer) : Player.Listener {
    private var tracker = PlayTracker()
    private var seeked = false
    private var ticker: Job? = null
    private var ticks = 0
    private var seconds = 0
    private var extending = false

    /** Whose queue this is. The player hears of a switch after the app has made it, so the app's user may already be the next one. */
    private var owner: Owner? = null

    private data class Owner(val session: Session, val api: AurralApi)

    private val api: AurralApi? get() = owner?.let(::apiOf)

    /** The app's API while [owner] is signed in, which may be a newer sign-in, otherwise the one they had. */
    private fun apiOf(owner: Owner): AurralApi =
        app.api.value?.takeIf { app.store.session.value?.let { it.isSameUser(owner.session) } == true } ?: owner.api

    private fun currentOwner(): Owner? {
        val session = app.store.session.value ?: return null
        return app.api.value?.let { Owner(session, it) }
    }

    fun start() {
        player.addListener(this)
        ticker = app.scope.launch {
            while (isActive) {
                delay(1_000)
                tick()
            }
        }
    }

    fun stop() {
        player.removeListener(this)
        ticker?.cancel()
        saveQueue()
    }

    /** Follows [next] from now on, which has gone on to the next song. */
    fun moveTo(next: ExoPlayer) {
        player.removeListener(this)
        player = next
        seeked = false
        next.addListener(this)
        onMediaItemTransition(next.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
    }

    private fun tick() {
        // Any the server couldn't take earlier, also while paused.
        if (++seconds % 30 == 0) app.sendPlays()
        if (!player.isPlaying) return
        val track = MediaItems.track(player.currentMediaItem) ?: return
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val heard = tracker.hear(player.currentPosition / 1000.0, (durationMs ?: 0L) / 1000.0, seeked)
        seeked = false
        if (!track.isPreview && track.reportPlays) {
            if (heard.nowPlaying) send { it.nowPlaying(track, durationMs ?: track.durationMs) }
            if (heard.played) recordPlay(track.copy(durationMs = durationMs ?: track.durationMs), System.currentTimeMillis())
        }
        if (++ticks % 30 == 0) saveQueue()
    }

    private fun recordPlay(track: Track, playedAt: Long) {
        val session = owner?.session ?: return
        app.recordPlay(HeldPlay(track, playedAt, session.serverUrl, session.user?.id))
    }

    private fun send(block: suspend (AurralApi) -> Unit) {
        val api = api ?: return
        app.scope.launch { runCatching { block(api) } }
    }

    private fun saveQueue() {
        val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        if (items.isEmpty()) return
        val tracks = items.map { MediaItems.track(it) }
        val current = tracks.getOrNull(player.currentMediaItemIndex)?.streamPath ?: return
        val paths = tracks.mapNotNull { it?.streamPath }
        val index = tracks.take(player.currentMediaItemIndex).count { it?.streamPath != null }
        val position = player.currentPosition
        if (paths.getOrNull(index) != current) return
        val session = app.store.session.value
        if (session != null && owner?.let { session.isSameUser(it.session) } == true) {
            app.store.saveQueueSource(app.queueOrder.source, tracks.mapNotNull { it?.key })
        }
        send { it.savePlayQueue(paths, index, position, app.connectWriterId) }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        tracker = PlayTracker()
        if (mediaItem != null) currentOwner()?.let { owner = it }
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) saveQueue()
        extendWithRadio()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) {
            tracker.pause()
            saveQueue()
        }
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) seeked = true
    }

    /**
     * With one song left and Autoplay on, adds a batch of radio from the
     * songs the queue played last. Leaves a repeating or shuffled queue alone.
     */
    private fun extendWithRadio() {
        val api = api ?: return
        if (extending || !app.store.settings.value.autoplay) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.shuffleModeEnabled) return
        val remaining = player.mediaItemCount - 1 - player.currentMediaItemIndex
        if (remaining > 1 || player.mediaItemCount == 0) return
        val tracks = (0 until player.mediaItemCount).mapNotNull { MediaItems.track(player.getMediaItemAt(it)) }
        val played = tracks.take(player.currentMediaItemIndex + 1)
        val seeds = played.mapNotNull { it.libraryTrackId }.takeLast(5)
        if (seeds.isEmpty()) return
        val exclude = tracks.mapNotNull { it.libraryTrackId }
        // Radio that had new songs goes on with them. After an album or playlist it stays in the Library.
        val inQueue = tracks.filter { it.isWholeOnly }
        val newSongEvery = if (inQueue.isEmpty()) NewSongs.OFF else app.newSongEvery
        val heard = app.missingNewSongs + inQueue.mapNotNull { it.trackMbid }
        extending = true
        app.scope.launch {
            try {
                val more = api.radio(trackIds = seeds, exclude = exclude, limit = 20, newSongEvery = newSongEvery, heard = heard)
                val options = MediaItems.options(app)
                val items = more.map { MediaItems.build(it, api, options, fromRadio = true) }
                // Meanwhile the queue may have been cleared for another user, or grown on its own.
                val left = player.mediaItemCount - 1 - player.currentMediaItemIndex
                if (items.isNotEmpty() && player.mediaItemCount > 0 && left <= 1 && app.api.value === api) {
                    val ended = player.playbackState == Player.STATE_ENDED
                    player.addMediaItems(items)
                    if (ended) {
                        player.seekToNextMediaItem()
                        player.prepare()
                        player.play()
                    }
                }
            } catch (_: Exception) {
                // Autoplay is a nicety: when the server can't build radio the queue just ends.
            } finally {
                extending = false
            }
        }
    }
}
