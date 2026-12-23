package com.aurral.tv.playback

import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.aurral.tv.AurralTvApp
import com.aurral.tv.data.PlaybackSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Evens out loudness the way Aurral's web player and Pocket do: Aurral
 * measures each file (in LUFS) and the player turns it toward -14 LUFS. Loud
 * tracks are turned down with the player's volume; quiet ones, if asked, are
 * turned up by at most 6 dB with Android's loudness enhancer.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Leveler(private val app: AurralTvApp, private var player: ExoPlayer, private val mix: VolumeMix) : Player.Listener {
    /** Aurral's answers by stream address, since two servers can share a path: a measurement, or null for none. */
    private val measured = HashMap<String, Double?>()
    private val asking = HashSet<String>()
    private var enhancer: LoudnessEnhancer? = null
    private var settingsJob: Job? = null

    /** How far the current song is turned up, in hundredths of a decibel. */
    var boostMb = 0
        private set

    fun start() {
        player.addListener(this)
        settingsJob = app.scope.launch { app.store.settings.collect { level() } }
    }

    fun stop() {
        player.removeListener(this)
        settingsJob?.cancel()
        enhancer?.release()
        enhancer = null
    }

    /** Levels [next] from now on. What turns the player before up, if anything, is the caller's to release. */
    fun moveTo(next: ExoPlayer): LoudnessEnhancer? {
        player.removeListener(this)
        val before = enhancer
        enhancer = null
        player = next
        next.addListener(this)
        level()
        return before
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = level()

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        enhancer?.release()
        enhancer = null
        level()
    }

    private fun level() {
        val settings = app.store.settings.value
        if (!settings.levelLoudTracks && !settings.turnUpQuietTracks) return setGain(1.0)
        val path = MediaItems.track(player.currentMediaItem)?.streamPath
        // A preview clip has no measurement.
        if (path == null) return setGain(1.0)
        val key = keyOf(path)
        if (measured.containsKey(key)) setGain(gainFor(measured[key], settings)) else setGain(1.0)
        // Ask about this song and the next, so the next starts at its level.
        ask(path)
        if (player.hasNextMediaItem()) {
            MediaItems.track(player.getMediaItemAt(player.nextMediaItemIndex))?.streamPath?.let(::ask)
        }
    }

    private fun ask(path: String) {
        val api = app.api.value ?: return
        val key = keyOf(path)
        if (measured.containsKey(key) || !asking.add(key)) return
        app.scope.launch {
            try {
                measured[key] = api.streamLoudness(path)
            } finally {
                asking.remove(key)
            }
            if (MediaItems.track(player.currentMediaItem)?.streamPath == path && keyOf(path) == key) {
                setGain(gainFor(measured[key], app.store.settings.value))
            }
        }
    }

    private fun keyOf(path: String): String = "${app.api.value?.serverUrl}|$path"

    private fun gainFor(lufs: Double?, settings: PlaybackSettings): Double {
        if (lufs == null) return 1.0
        val gain = 10.0.pow((TARGET_LUFS - lufs) / 20)
        val most = if (settings.turnUpQuietTracks) 10.0.pow(MOST_TURNED_UP_DB / 20) else 1.0
        return min(most, if (settings.levelLoudTracks) gain else max(1.0, gain))
    }

    private fun setGain(gain: Double) {
        mix.level = min(gain, 1.0).toFloat()
        boostMb = if (gain > 1.0) (2000 * log10(gain)).roundToInt() else 0
        if (boostMb <= 0) {
            enhancer?.enabled = false
            return
        }
        val session = player.audioSessionId
        if (session == C.AUDIO_SESSION_ID_UNSET) return
        // Some TVs refuse audio effects; the song then just plays at its own level.
        runCatching {
            val effect = enhancer ?: LoudnessEnhancer(session).also { enhancer = it }
            effect.setTargetGain(boostMb)
            effect.enabled = true
        }
    }

    private companion object {
        /** The web player's target. */
        const val TARGET_LUFS = -14.0
        /** Covers tracks down to -20 LUFS; past that a limiter would flatten dynamic recordings. */
        const val MOST_TURNED_UP_DB = 6.0
    }
}
