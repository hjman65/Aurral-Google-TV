package com.aurral.tv.playback

import androidx.media3.common.Player

/**
 * Goes on to the next song after one that failed, if there is one. An error
 * leaves [Player.getPlayWhenReady] as it was, so a paused queue stays paused
 * and a playing one plays on.
 */
fun Player.skipFailedSong() {
    if (!hasNextMediaItem()) return
    seekToNextMediaItem()
    prepare()
}
