package com.aurral.tv.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Shuffle, as this app does it: in the queue itself, so the queue shows what
 * plays next, with the order it had kept to put it back. The screen works the
 * player through its session and a remote player's commands reach it
 * directly, so both share this.
 */
class QueueOrder {
    var shuffled by mutableStateOf(false)
        private set

    /** Where each entry was before the shuffle, by entry id. */
    private var original: Map<String, Int> = emptyMap()

    /**
     * Replaces the queue with [items], or with [shuffledItems], the same ones
     * in the order to play them. [start] counts in the one that plays.
     */
    fun play(
        player: Player,
        items: List<MediaItem>,
        shuffledItems: List<MediaItem>?,
        start: Int,
        startPositionMs: Long = 0,
        paused: Boolean = false,
    ) {
        player.shuffleModeEnabled = false
        shuffled = shuffledItems != null
        original = if (shuffled) orderOf(items) else emptyMap()
        player.setMediaItems(shuffledItems ?: items, start, startPositionMs)
        player.prepare()
        player.playWhenReady = !paused
    }

    /**
     * On shuffles the songs after the current one. Off puts the songs still
     * to come back in the order they had; songs added since go last.
     */
    fun setShuffled(player: Player, on: Boolean) {
        if (on == shuffled) return
        val items = player.items()
        val upcoming = items.drop(player.currentMediaItemIndex + 1)
        val reordered = if (on) upcoming.shuffled() else unshuffled(upcoming)
        original = if (on) orderOf(items) else emptyMap()
        shuffled = on
        player.replaceUpcoming(reordered)
    }

    /** [items] in the order they had before the shuffle. */
    fun unshuffled(items: List<MediaItem>): List<MediaItem> =
        if (shuffled) items.sortedBy { original[MediaItems.entryId(it)] ?: Int.MAX_VALUE } else items

    fun clear() {
        shuffled = false
        original = emptyMap()
    }

    private fun orderOf(items: List<MediaItem>): Map<String, Int> =
        items.withIndex().associate { (index, item) -> MediaItems.entryId(item) to index }
}

fun Player.items(): List<MediaItem> = (0 until mediaItemCount).map(::getMediaItemAt)

/** Puts [items] in place of everything after the current song, which plays on. */
fun Player.replaceUpcoming(items: List<MediaItem>) {
    val from = currentMediaItemIndex + 1
    if (from < mediaItemCount || items.isNotEmpty()) replaceMediaItems(from.coerceAtMost(mediaItemCount), mediaItemCount, items)
}

/** Plays, also after an error, or from the top once the queue has played out. */
fun Player.playOn() {
    if (playbackState == Player.STATE_IDLE) prepare()
    if (playbackState == Player.STATE_ENDED) seekTo(0, 0)
    play()
}

fun Player.cycleRepeat() {
    repeatMode = when (repeatMode) {
        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }
}
