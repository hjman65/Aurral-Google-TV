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

    @After fun release() = player.release()

    private fun queue(songs: Int, onError: () -> Unit) {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errors += 1
                onError()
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
        queue(songs = 2) { if (errors == 1) player.skipFailedSong() }
        player.prepare()
        waitUntil("both songs failed") { errors == 2 }
        assertEquals(1, player.currentMediaItemIndex)
        assertFalse(player.playWhenReady)
    }

    @Test fun `a playing queue plays on after a song that failed`() {
        queue(songs = 2) { if (errors == 1) player.skipFailedSong() }
        player.prepare()
        player.play()
        waitUntil("both songs failed") { errors == 2 }
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.playWhenReady)
    }
}
