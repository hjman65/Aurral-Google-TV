package com.aurral.tv.playback

import androidx.annotation.OptIn
import androidx.media3.common.FlagSet
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Now Playing's red message is about the song it is shown under. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PlayerControllerErrorTest {
    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val player = ExoPlayer.Builder(app).build().apply {
        setMediaItems(listOf("first", "second").map { MediaItem.Builder().setMediaId(it).setUri("https://aurral.example/$it").build() })
    }
    private val screen = PlayerController(app)

    @After fun release() = player.release()

    private fun fail(entry: String) {
        app.songProblem = SongProblem.MISSING
        app.failedEntry = entry
        screen.onPlayerError(PlaybackException("refused", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        update()
    }

    private fun update() = screen.onEvents(player, Player.Events(FlagSet.Builder().build()))

    @Test fun `it stays under the song that failed`() {
        fail("first")
        assertEquals(SongProblem.MISSING.song, screen.error)
    }

    @Test fun `it goes when the next song is up`() {
        fail("first")
        player.seekToNextMediaItem()
        update()
        assertNull(screen.error)
    }

    @Test fun `it never shows under the next song when that is already up`() {
        player.seekToNextMediaItem()
        fail("first")
        assertNull(screen.error)
    }
}
