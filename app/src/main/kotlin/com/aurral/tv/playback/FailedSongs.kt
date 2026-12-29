package com.aurral.tv.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Goes on to the next song after one that failed, until [MOST] in a row have.
 * Then the trouble is more likely the server than the songs, and going on
 * would run through the whole queue, for ever if it repeats.
 *
 * An error leaves [Player.getPlayWhenReady] as it was, so a paused queue
 * stays paused and a playing one plays on.
 */
class FailedSongs(private var player: Player, private val onStopped: () -> Unit) : Player.Listener {
    private var inARow = 0

    /** Where the current song was when it began to be heard; null until it is. */
    private var heardFrom: Long? = null

    fun start() = player.addListener(this)

    fun stop() = player.removeListener(this)

    /** Follows [next], which a crossfade has started on its song. The one before it played. */
    fun moveTo(next: Player) {
        player.removeListener(this)
        player = next
        inARow = 0
        heardFrom = if (next.isPlaying) next.currentPosition else null
        next.addListener(this)
    }

    /** The current song failed and nothing else can be done for it. */
    fun skip() {
        noteHeard()
        heardFrom = null
        inARow += 1
        if (inARow >= MOST) {
            // Pressing play tries again from here.
            inARow = 0
            if (player.playWhenReady) {
                player.pause()
                onStopped()
            }
            return
        }
        if (!player.hasNextMediaItem()) return
        player.seekToNextMediaItem()
        player.prepare()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) heardFrom = player.currentPosition else noteHeard()
    }

    /** A song skipped after it was heard counts too. The player is already on the next one, so its place comes from here. */
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK) return
        noteHeard(oldPosition.positionMs)
        heardFrom = if (player.isPlaying) newPosition.positionMs else null
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // Going on by itself means the song before played to its end.
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) inARow = 0
        heardFrom = if (player.isPlaying) player.currentPosition else null
    }

    /** A moment's sound isn't enough: a broken file can start and then fail. */
    private fun noteHeard(position: Long = player.currentPosition) {
        val from = heardFrom ?: return
        if (position - from >= HEARD_MS) inARow = 0
    }

    companion object {
        const val MOST = 3
        private const val HEARD_MS = 1_000L
    }
}
