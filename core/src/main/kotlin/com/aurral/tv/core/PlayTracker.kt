package com.aurral.tv.core

/**
 * Decides when a track counts as played, with the Aurral web player's rule:
 * the listener has heard half of it or four minutes, whichever comes first.
 * Seeking adds no listening time, and a track of 30 seconds or less never
 * counts. Make one per track.
 */
class PlayTracker {
    private var listenedSec = 0.0
    private var lastPositionSec: Double? = null
    private var announced = false
    private var counted = false

    data class Heard(
        /** Time to send now playing: once per start or resume, once the length is known or long enough has passed. */
        val nowPlaying: Boolean,
        /** The listener has heard enough for a play. True on one report only. */
        val played: Boolean,
    )

    /**
     * One progress report. [seeked] marks a report right after a seek, whose
     * jump is not listening.
     */
    fun hear(positionSec: Double, durationSec: Double, seeked: Boolean = false): Heard {
        val advanced = lastPositionSec?.let { positionSec - it } ?: 0.0
        lastPositionSec = positionSec
        if (seeked || advanced <= 0 || advanced > MAX_REPORT_GAP_SEC) return NOTHING
        listenedSec += advanced

        val nowPlaying = !announced && (durationSec > 0 || listenedSec >= NOW_PLAYING_WAIT_SEC)
        announced = announced || nowPlaying
        if (counted || durationSec <= MIN_DURATION_SEC) return Heard(nowPlaying, false)
        counted = listenedSec >= minOf(durationSec / 2, MAX_LISTEN_SEC)
        return Heard(nowPlaying, counted)
    }

    /** Playback paused: the next listening says now playing again. */
    fun pause() {
        announced = false
        lastPositionSec = null
    }

    val listenedSeconds: Double get() = listenedSec

    companion object {
        const val MIN_DURATION_SEC = 30.0
        const val MAX_LISTEN_SEC = 240.0
        /** Reports come about a second apart, so a bigger jump is an unflagged seek. */
        const val MAX_REPORT_GAP_SEC = 10.0
        const val NOW_PLAYING_WAIT_SEC = 10.0
        private val NOTHING = Heard(nowPlaying = false, played = false)
    }
}

/** The index of the synced lyric line sung at [positionMs], or -1 before the first. */
fun Lyrics.lineAt(positionMs: Long): Int {
    if (!synced) return -1
    var current = -1
    for ((index, line) in lines.withIndex()) {
        val start = line.start ?: continue
        if (start <= positionMs) current = index else break
    }
    return current
}

/** A position as the player shows it: 3:07, or 1:02:45 past an hour. */
fun formatDuration(ms: Long?): String {
    if (ms == null || ms < 0) return "--:--"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
