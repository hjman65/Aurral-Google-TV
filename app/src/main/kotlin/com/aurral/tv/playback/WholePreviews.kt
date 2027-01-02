package com.aurral.tv.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.Track
import com.aurral.tv.core.isWholeOnly
import com.aurral.tv.core.wholePreviewPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Plays the whole of songs the Library doesn't have, which the server finds
 * online, and their 30-second clips when it can't. Finding one takes the server
 * a moment, so it is told of the next song while the current one plays.
 */
@OptIn(UnstableApi::class)
class WholePreviews(private val app: AurralTvApp, private val current: () -> Player) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The entry the server was last told of. */
    private var prepared: String? = null

    /** How many of radio's new songs in a row the server couldn't find. */
    private var missedInARow = 0

    fun start() {
        scope.launch {
            while (isActive) {
                delay(1_000)
                prepareNext()
            }
        }
    }

    fun stop() = scope.cancel()

    private suspend fun prepareNext() {
        val player = current()
        // Someone skipping through songs isn't going to hear most of them.
        if (!player.isPlaying || player.currentPosition < SETTLED_MS || !player.hasNextMediaItem()) return
        val item = player.getMediaItemAt(player.nextMediaItemIndex)
        val entry = MediaItems.entryId(item)
        if (entry == prepared || !MediaItems.isWholePreview(item)) return
        prepared = entry
        val track = MediaItems.track(item) ?: return
        val found = app.api.value?.prepareWholePreview(track.wholePreviewPath() ?: return) ?: return
        if (found) {
            missedInARow = 0
            return
        }
        // The queue may have moved on in the meantime, and a song already playing falls back by itself.
        val now = current()
        val at = now.nextMediaItemIndex
        if (at != C.INDEX_UNSET && MediaItems.entryId(now.getMediaItemAt(at)) == entry && !useClip(now, at)) now.removeMediaItem(at)
        if (track.isWholeOnly) missed(track, MOST_MISSED)
    }

    /** The current song, which has no clip, can't be found. Called before the next one is gone on to. */
    fun currentMissed() {
        val track = MediaItems.track(current().currentMediaItem)?.takeIf { it.isWholeOnly } ?: return
        // One sooner than the music would stop over it.
        missed(track, FailedSongs.MOST - 1)
    }

    /**
     * Radio's new song [track] can't be found, so it isn't to be offered again. When it is the
     * [most]th in a row YouTube is the trouble, and the radio goes on with only the Library.
     */
    private fun missed(track: Track, most: Int) {
        track.trackMbid?.let { app.missingNewSongs += it }
        if (++missedInARow < most) return
        missedInARow = 0
        val player = current()
        for (at in player.mediaItemCount - 1 downTo player.currentMediaItemIndex + 1) {
            if (MediaItems.track(player.getMediaItemAt(at))?.isWholeOnly == true) player.removeMediaItem(at)
        }
    }

    /**
     * Plays the clip in place of a whole song that failed. False when that isn't
     * what failed, or when enough was heard that starting again would be odd.
     */
    fun playClip(): Boolean {
        val player = current()
        if (!MediaItems.isWholePreview(player.currentMediaItem) || player.currentPosition >= SETTLED_MS) return false
        if (!useClip(player, player.currentMediaItemIndex)) return false
        player.seekTo(0)
        player.prepare()
        return true
    }

    private fun useClip(player: Player, at: Int): Boolean {
        val item = player.getMediaItemAt(at)
        val track = MediaItems.track(item)?.takeUnless { it.isWholeOnly } ?: return false
        player.replaceMediaItem(
            at,
            MediaItems.build(
                track,
                app.api.value,
                MediaItems.options(app),
                fromRadio = MediaItems.isFromRadio(item),
                entryId = MediaItems.entryId(item),
                clipOnly = true,
            ),
        )
        return true
    }

    /** Takes the server's word that it can't find a whole song, as each time it is asked it looks for several seconds. */
    class RetryPolicy : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val refused = loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException
            // Further into a song it did find it.
            val notFound = refused?.responseCode == 404 && refused.dataSpec.position == 0L &&
                refused.dataSpec.uri.path?.endsWith("/api/previews") == true
            return if (notFound) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
        }
    }

    private companion object {
        const val SETTLED_MS = 5_000L
        const val MOST_MISSED = 3
    }
}
