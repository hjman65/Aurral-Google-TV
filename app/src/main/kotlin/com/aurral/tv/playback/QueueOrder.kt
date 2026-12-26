package com.aurral.tv.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.toTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
     * The part of the Library the queue is a stretch of, when it was started from a list that
     * loads as it scrolls. Shuffle then plays from all of it, not only from what had loaded.
     */
    var source: LibrarySource? = null
        private set
    /** The entries [source]'s list put here, and the ones drawn from the rest of it since. */
    private var listed: Set<String> = emptySet()
    private var drawn: Set<String> = emptySet()
    /** What was up next when shuffle went on, for when it goes off again. */
    private var aside: List<MediaItem> = emptyList()
    /** The entries before the one the queue started at, which weren't played: shuffle mixes them in too. */
    private var skipped: Set<String> = emptySet()
    /** The ones of those a shuffle has mixed in, in order. */
    private var mixedIn: List<MediaItem> = emptyList()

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
        source: LibrarySource? = null,
    ) {
        player.shuffleModeEnabled = false
        started(items, shuffledItems != null, start, source)
        player.setMediaItems(shuffledItems ?: items, start, startPositionMs)
        player.prepare()
        player.playWhenReady = !paused
    }

    /** Takes in a new queue: [items] in order, playing from [start], or [shuffled] from the first. */
    fun started(items: List<MediaItem>, shuffled: Boolean, start: Int = 0, source: LibrarySource? = null) {
        this.shuffled = shuffled
        original = if (shuffled) orderOf(items) else emptyMap()
        this.source = source
        listed = if (source != null) items.mapTo(HashSet(), MediaItems::entryId) else emptySet()
        drawn = emptySet()
        aside = emptyList()
        skipped = if (shuffled) emptySet() else items.take(start).mapTo(HashSet(), MediaItems::entryId)
        mixedIn = emptyList()
    }

    /**
     * On shuffles the songs after the current one, and those before it that
     * starting partway down a list passed over. Off puts the songs still to
     * come back in the order they had; songs added since go last.
     */
    fun setShuffled(player: Player, on: Boolean) {
        if (on == shuffled) return
        if (on) shuffle(player) else unshuffle(player)
        shuffled = on
        drawn = emptySet()
    }

    private fun shuffle(player: Player) {
        val items = player.items()
        val upcoming = items.drop(player.currentMediaItemIndex + 1)
        original = orderOf(items)
        aside = if (source != null) upcoming else emptyList()
        mixedIn = items.take(player.currentMediaItemIndex).takeWhile { MediaItems.entryId(it) in skipped }
        skipped = emptySet()
        if (mixedIn.isNotEmpty()) player.removeMediaItems(0, mixedIn.size)
        player.replaceUpcoming((mixedIn + upcoming).shuffled())
    }

    private fun unshuffle(player: Player) {
        val items = player.items()
        val (past, upcoming) = items.withIndex().partition { it.index <= player.currentMediaItemIndex }.let { (a, b) -> a.map { it.value } to b.map { it.value } }
        val before: List<MediaItem>
        val after: List<MediaItem>
        if (drawn.isEmpty()) {
            // The ones above the current song go back above it.
            val place = player.currentMediaItem?.let { original[MediaItems.entryId(it)] } ?: Int.MAX_VALUE
            val above = mixedIn.map(MediaItems::entryId).filterTo(HashSet()) { (original[it] ?: Int.MAX_VALUE) < place }
            unshuffled(upcoming).partition { MediaItems.entryId(it) in above }.let { before = it.first; after = it.second }
        } else {
            val passed = past.mapTo(HashSet(), MediaItems::entryId)
            val known = drawn + (mixedIn + aside).map(MediaItems::entryId)
            before = mixedIn.filter { MediaItems.entryId(it) !in passed }
            after = aside.filter { MediaItems.entryId(it) !in passed } + upcoming.filter { MediaItems.entryId(it) !in known }
        }
        player.replaceUpcoming(after)
        if (before.isNotEmpty()) player.addMediaItems(0, before)
        skipped = before.mapTo(HashSet(), MediaItems::entryId)
        original = emptyMap()
        aside = emptyList()
        mixedIn = emptyList()
    }

    /**
     * Puts [songs], drawn from all of [source], up next in place of the stretch of it the queue
     * had. Songs the listener queued themselves stay, ahead of them.
     */
    fun drawFrom(player: Player, songs: List<MediaItem>) {
        if (!shuffled || source == null || songs.isEmpty()) return
        val items = player.items()
        val (past, upcoming) = items.withIndex().partition { it.index <= player.currentMediaItemIndex }
        val own = upcoming.map { it.value }.filter { MediaItems.entryId(it).let { id -> id !in listed && id !in drawn } }
        drawn = songs.mapTo(HashSet(), MediaItems::entryId)
        original = orderOf(unshuffled(past.map { it.value }) + own + songs)
        player.replaceUpcoming(own + songs)
    }

    /** [items] in the order they had before the shuffle. */
    fun unshuffled(items: List<MediaItem>): List<MediaItem> =
        if (shuffled) items.sortedBy { original[MediaItems.entryId(it)] ?: Int.MAX_VALUE } else items

    fun clear() {
        shuffled = false
        original = emptyMap()
        source = null
        listed = emptySet()
        drawn = emptySet()
        aside = emptyList()
        skipped = emptySet()
        mixedIn = emptyList()
    }

    private fun orderOf(items: List<MediaItem>): Map<String, Int> =
        items.withIndex().associate { (index, item) -> MediaItems.entryId(item) to index }
}

/**
 * Turns shuffle on or off, for the screen and remote players alike. A queue that is a stretch of
 * the Library shuffles at once, then takes its next songs from all of it when Aurral has drawn them.
 */
fun AurralTvApp.shuffleQueue(on: Boolean, player: () -> Player?) {
    val order = queueOrder
    if (on == order.shuffled) return
    order.setShuffled(player() ?: return, on)
    val source = order.source ?: return
    val api = api.value ?: return
    if (!on) return
    scope.launch {
        val songs = try {
            api.randomLibraryTracks(source).map { it.toTrack() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@launch // The queue is shuffled as it was, which is still a shuffle.
        }
        val now = player() ?: return@launch
        if (order.source !== source || this@shuffleQueue.api.value !== api) return@launch
        val heard = now.items().take(now.currentMediaItemIndex + 1).mapNotNullTo(HashSet()) { MediaItems.track(it)?.key }
        val options = MediaItems.options(this@shuffleQueue)
        order.drawFrom(now, songs.filter { it.isPlayable && it.key !in heard }.map { MediaItems.build(it, api, options) })
    }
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
