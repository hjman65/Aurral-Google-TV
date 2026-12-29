package com.aurral.tv.playback

import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration

/** A real player whose songs all fail to load, as from a server that refuses them. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class FailedSongsTest {
    private class Refusing : BaseDataSource(true) {
        override fun open(dataSpec: DataSpec): Long = throw IOException("refused")
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = throw IOException("refused")
        override fun getUri(): Uri? = null
        override fun close() = Unit
    }

    private val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext())
        .setMediaSourceFactory(ProgressiveMediaSource.Factory { Refusing() }.setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0)))
        .build()
    private var errors = 0
    private var stops = 0
    private val failedSongs = FailedSongs(player) { stops += 1 }.also { it.start() }

    @After fun release() = player.release()

    private fun queue(songs: Int, onSecondError: () -> Unit = {}) {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errors += 1
                failedSongs.skip(SongProblem.of(error, isPreview = false))
                if (errors == 2) onSecondError()
            }
        })
        player.setMediaItems((1..songs).map { MediaItem.fromUri("https://aurral.example/$it") })
    }

    private fun waitUntil(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!done()) {
            if (System.nanoTime() > end) throw AssertionError("Not in time: $what ($errors errors, on song ${player.currentMediaItemIndex})")
            // Moves the clock on too, which the player waits by.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(5)
        }
    }

    @Test fun `a paused queue stays paused on the song after one that failed`() {
        queue(songs = 2)
        player.prepare()
        waitUntil("both songs failed") { errors == 2 }
        assertEquals(1, player.currentMediaItemIndex)
        assertFalse(player.playWhenReady)
    }

    @Test fun `a playing queue plays on after a song that failed`() {
        queue(songs = 2)
        player.prepare()
        player.play()
        waitUntil("both songs failed") { errors == 2 }
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.playWhenReady)
    }

    /** Gives a queue that would go on for ever time to show it. */
    private fun waitAWhile() = repeat(40) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        Thread.sleep(5)
    }

    @Test fun `a repeating queue stops after three songs in a row failed, and play tries again`() {
        queue(songs = 5)
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.prepare()
        player.play()
        waitUntil("the music stopped") { stops == 1 }
        waitAWhile()
        assertEquals(3, errors)
        assertEquals(2, player.currentMediaItemIndex)
        assertFalse(player.playWhenReady)

        player.playOn()
        waitUntil("the music stopped again") { stops == 2 }
        waitAWhile()
        assertEquals(6, errors)
    }

    @Test fun `a queue of one song that repeats stops too`() {
        queue(songs = 1)
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.prepare()
        player.play()
        waitUntil("the music stopped") { stops == 1 }
        waitAWhile()
        assertEquals(3, errors)
    }

    @Test fun `a paused queue gives up without saying the music stopped`() {
        queue(songs = 5)
        player.prepare()
        waitUntil("three songs failed") { errors == 3 }
        waitAWhile()
        assertEquals(3, errors)
        assertEquals(0, stops)
    }

    @Test fun `a song that played to its end starts the count again`() {
        queue(songs = 5) { failedSongs.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) }
        player.prepare()
        player.play()
        waitUntil("the music stopped") { stops == 1 }
        assertEquals(5, errors)
    }

    /** Skips from [heardMs] into a song, after two that failed, then has the rest fail. Returns how many failed in all. */
    private fun failuresAfterSkippingAt(heardMs: Long): Int {
        fun at(ms: Long) = Player.PositionInfo(null, 0, null, null, 0, ms, ms, -1, -1)
        queue(songs = 6) {
            failedSongs.onIsPlayingChanged(true)
            failedSongs.onPositionDiscontinuity(at(heardMs), at(0), Player.DISCONTINUITY_REASON_SEEK)
            failedSongs.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        }
        player.prepare()
        player.play()
        waitUntil("the music stopped") { stops == 1 }
        return errors
    }

    @Test fun `skipping a song that was heard starts the count again`() = assertEquals(5, failuresAfterSkippingAt(30_000))

    @Test fun `skipping a song before it was heard doesn't`() = assertEquals(3, failuresAfterSkippingAt(200))
}
