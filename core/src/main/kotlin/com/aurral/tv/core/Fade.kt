package com.aurral.tv.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * How long a song of [durationMs] fades into the next, given the [seconds]
 * chosen. A fade takes at most a quarter of either song, and null means one
 * is too short to fade at all.
 */
fun fadeLengthMs(seconds: Int, durationMs: Long, nextDurationMs: Long?): Long? {
    val shorter = minOf(durationMs, nextDurationMs?.takeIf { it > 0 } ?: durationMs)
    return minOf(seconds * 1000L, shorter / 4).takeIf { it >= 1_000 }
}

/** Volume of the song coming in, [progress] of the way through. With [fadeOut] it keeps the loudness even. */
fun fadeIn(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI / 2).toFloat()

fun fadeOut(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * PI / 2).toFloat().coerceAtLeast(0f)

/** Whether [next] comes from the same album, so the two may be meant to run together. */
fun Track.flowsInto(next: Track): Boolean = when {
    libraryAlbumId != null && next.libraryAlbumId != null -> libraryAlbumId == next.libraryAlbumId
    else -> !album.isNullOrBlank() && album == next.album && artist == next.artist
}
