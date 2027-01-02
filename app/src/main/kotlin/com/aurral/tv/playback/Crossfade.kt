package com.aurral.tv.playback

import android.media.audiofx.LoudnessEnhancer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.fadeIn
import com.aurral.tv.core.fadeLengthMs
import com.aurral.tv.core.fadeOut
import com.aurral.tv.core.flowsInto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Fades each song into the next. ExoPlayer plays one song at a time, so the
 * next song gets a player of its own, which starts it silently, takes over
 * the queue and becomes the main player ([switchTo]). The finishing song
 * plays on to its end where it always was and is only turned down: moving
 * it to another player while it's heard makes it stutter.
 */
@OptIn(UnstableApi::class)
class Crossfade(
    private val app: AurralTvApp,
    private var player: ExoPlayer,
    private val mix: VolumeMix,
    private val leveler: Leveler,
    private val newPlayer: () -> ExoPlayer,
    /** Has only one player at a time answer for the TV's audio focus. */
    private val setOwnsFocus: (ExoPlayer, Boolean) -> Unit,
    /** Makes a player the one everything else follows. */
    private val switchTo: (ExoPlayer) -> Unit,
) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The song after [after], loaded and waiting to start. */
    private class Incoming(val player: ExoPlayer, val item: MediaItem, val after: String)

    /** The finishing song, being turned down from [startMs] over [lengthMs]. */
    private class Outgoing(val player: ExoPlayer, val startMs: Long, val lengthMs: Long, val level: Float) : Player.Listener {
        var enhancer: LoudnessEnhancer? = null
        var ended = false

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) ended = true
        }
    }

    private var incoming: Incoming? = null
    private var outgoing: Outgoing? = null
    /** An entry the next song didn't load in time for; it ends the ordinary way. */
    private var missed: String? = null
    private var gaveUpFocus = false

    fun start() {
        player.addListener(this)
        scope.launch { while (isActive) delay(step()) }
    }

    fun stop() {
        player.removeListener(this)
        scope.cancel()
        dropIncoming()
        endFade()
    }

    /** Does what is due, and says how long until the next look. */
    private fun step(): Long {
        outgoing?.let { return follow(it) }
        val seconds = app.store.settings.value.crossfadeSeconds
        if (seconds <= 0) {
            dropIncoming()
            return 1_000
        }
        if (!player.isPlaying) return 500
        val entry = player.currentMediaItem?.let(MediaItems::entryId) ?: return 500
        val durationMs = player.duration
        val lengthMs = fadeLength(seconds, durationMs)
        if (lengthMs == null || entry == missed) {
            dropIncoming()
            return 500
        }
        val startMs = durationMs - lengthMs
        val left = startMs - player.currentPosition
        if (left > LOAD_AHEAD_MS) return (left - LOAD_AHEAD_MS).coerceIn(10, 1_000)
        val item = player.getMediaItemAt(player.nextMediaItemIndex)
        // The queue may have changed since it was loaded.
        val loaded = incoming?.takeIf { it.item == item && it.after == entry }
        if (loaded == null && left < LOAD_AT_LEAST_MS) {
            // Too late to load it, and to tell this player to stop at the song's end without a hitch.
            missed = entry
            dropIncoming()
            return 500
        }
        val next = loaded ?: load(item, entry)
        if (left > FOCUS_AHEAD_MS) return (left - FOCUS_AHEAD_MS).coerceIn(1, 200)
        if (!next.isReady() || left < -LATE_MS) {
            missed = entry
            dropIncoming()
            return 500
        }
        if (!gaveUpFocus) {
            // A little ahead of the next player asking for it, or this one would be told
            // that something else has started and pause.
            gaveUpFocus = true
            setOwnsFocus(player, false)
        }
        if (left > 0) return left
        handOver(next, startMs, lengthMs)
        return FRAME_MS
    }

    /** How long the current song should fade, or null when it shouldn't. */
    private fun fadeLength(seconds: Int, durationMs: Long): Long? {
        if (durationMs == C.TIME_UNSET || !player.hasNextMediaItem() || player.repeatMode == Player.REPEAT_MODE_ONE) return null
        val song = MediaItems.track(player.currentMediaItem) ?: return null
        val next = MediaItems.track(player.getMediaItemAt(player.nextMediaItemIndex)) ?: return null
        // A clip stops partway through its song, with no end to fade.
        if (song.isPreview && !MediaItems.isWholePreview(player.currentMediaItem)) return null
        if (next.isPreview && !MediaItems.isWholePreview(player.getMediaItemAt(player.nextMediaItemIndex))) return null
        // An album played in order keeps the joins its makers gave it.
        if (!app.queueOrder.shuffled && song.flowsInto(next)) return null
        return fadeLengthMs(seconds, durationMs, next.durationMs)
    }

    private fun load(item: MediaItem, after: String): Incoming {
        dropIncoming()
        // Told this early, the player hasn't begun on the next song and carries on undisturbed.
        player.pauseAtEndOfMediaItems = true
        val loaded = newPlayer().apply {
            volume = 0f
            setMediaItem(item)
            prepare()
        }
        return Incoming(loaded, item, after).also { incoming = it }
    }

    /** Loaded, and of a kind this TV can play. One that isn't is left to the ordinary way, which can ask for another. */
    private fun Incoming.isReady(): Boolean = player.playbackState == Player.STATE_READY && player.playerError == null &&
        player.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)

    private fun handOver(next: Incoming, startMs: Long, lengthMs: Long) {
        val old = player
        val new = next.player
        val items = old.items()
        val at = old.nextMediaItemIndex
        // The rest of the queue goes around the song already loaded.
        new.addMediaItems(items.drop(at + 1))
        new.addMediaItems(0, items.take(at))
        new.repeatMode = old.repeatMode
        new.shuffleModeEnabled = old.shuffleModeEnabled

        incoming = null
        gaveUpFocus = false
        missed = null
        old.removeListener(this)
        val out = Outgoing(old, startMs, lengthMs, mix.level).also { outgoing = it }
        old.addListener(out)
        mix.moveTo(new, fade = 0f)
        out.enhancer = leveler.moveTo(new)
        player = new
        setOwnsFocus(new, true)
        // Playing before anyone looks, so nothing takes it for a pause.
        new.play()
        switchTo(new)
        new.addListener(this)
    }

    /** One moment of a fade. Each song goes by its own position, so one slow to start isn't cut short. */
    private fun follow(out: Outgoing): Long {
        val gone = (out.player.currentPosition - out.startMs).toFloat() / out.lengthMs
        val done = out.ended || gone >= 1f || out.player.playbackState == Player.STATE_ENDED || out.player.playerError != null
        if (done) {
            out.player.volume = 0f
        } else {
            // Also held back while another app has the sound for a moment.
            out.player.playWhenReady = player.playWhenReady && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
            out.player.volume = out.level * fadeOut(gone)
        }
        val into = player.currentPosition.toFloat() / out.lengthMs
        mix.fade = fadeIn(into)
        if (into >= 1f && done) endFade()
        return FRAME_MS
    }

    /** Leaves the current song to end by itself, with the next one following in the same player. */
    private fun dropIncoming() {
        val dropped = incoming ?: return
        incoming = null
        dropped.player.release()
        player.pauseAtEndOfMediaItems = false
        if (gaveUpFocus) setOwnsFocus(player, true)
        gaveUpFocus = false
    }

    /** The song that was finishing is done with; the main player goes on alone at its own volume. */
    private fun endFade() {
        outgoing?.let {
            runCatching { it.enhancer?.release() }
            it.player.release()
        }
        outgoing = null
        if (mix.fade != 1f) mix.fade = 1f
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        // Skipping or moving within a song ends a fade there and then.
        if (reason == Player.DISCONTINUITY_REASON_SEEK) startOver()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = startOver()

    /** The song ran out before its fade began, as when the TV was too busy. The music goes on without one. */
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) return
        startOver()
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
        player.play()
    }

    private fun startOver() {
        missed = null
        dropIncoming()
        endFade()
    }

    private companion object {
        const val LOAD_AHEAD_MS = 10_000L
        const val LOAD_AT_LEAST_MS = 1_000L
        const val FOCUS_AHEAD_MS = 150L
        const val FRAME_MS = 20L
        /** Past this, as after moving to the very end of a song, there is too little left to fade. */
        const val LATE_MS = 500L
    }
}
