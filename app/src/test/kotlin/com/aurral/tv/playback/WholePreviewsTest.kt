package com.aurral.tv.playback

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.NewSongs
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.core.User
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** A real player and a pretend server that can find the whole of some songs, and has a clip of each. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class WholePreviewsTest {
    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val asked = CopyOnWriteArrayList<String>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.url.queryParameter("trackName") ?: request.url.queryParameter("track")
                val prepare = request.url.queryParameter("prepare")
                return when (request.url.encodedPath) {
                    "/api/previews" -> {
                        asked += "whole $name" + prepare?.let { " $it" }.orEmpty()
                        if (name == "Lost") MockResponse(code = 404) else if (prepare != null) MockResponse(code = 204) else sound(WHOLE_SECONDS)
                    }
                    "/api/deezer/preview" -> sound(CLIP_SECONDS).also { asked += "clip $name" }
                    else -> MockResponse(code = 503)
                }
            }
        }
    }
    private val player = ExoPlayer.Builder(app)
        .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(app.http)).setLoadErrorHandlingPolicy(WholePreviews.RetryPolicy()))
        .build()
    private val wholePreviews = WholePreviews(app) { player }
    private var fellBack = 0

    @Before fun start() {
        server.start()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (wholePreviews.playClip()) fellBack += 1
            }
        })
    }

    @After fun close() {
        wholePreviews.stop()
        player.release()
        server.close()
    }

    /** Silence, as a WAV file. */
    private fun sound(seconds: Int): MockResponse {
        val bytes = seconds * 8_000
        val wav = Buffer().writeUtf8("RIFF").writeIntLe(36 + bytes).writeUtf8("WAVEfmt ").writeIntLe(16)
            .writeShortLe(1).writeShortLe(1).writeIntLe(8_000).writeIntLe(8_000).writeShortLe(1).writeShortLe(8)
            .writeUtf8("data").writeIntLe(bytes).write(ByteArray(bytes) { 128.toByte() })
        return MockResponse.Builder().body(wav).addHeader("Content-Type", "audio/wav").build()
    }

    private fun play(vararg names: String, features: List<String> = listOf("fullPreviews")) {
        app.signIn(Session(server.url("/").toString().trimEnd('/'), token = "t", user = User(1, "ana"), features = features))
        val options = MediaItems.options(app)
        player.setMediaItems(
            names.map {
                MediaItems.build(Track(key = "clip:$it", title = it, artist = "A", previewUrl = "/api/deezer/preview?artist=A&track=$it"), app.api.value, options)
            },
        )
        player.prepare()
    }

    private fun waitUntil(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!done()) {
            if (System.nanoTime() > end) throw AssertionError("Not in time: $what. Asked for $asked, ${player.playerError}")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun waitUntilReady() = waitUntil("it is ready") { player.playbackState == Player.STATE_READY }

    @Test fun `a preview plays the whole song`() {
        play("Found")
        waitUntilReady()
        assertEquals(WHOLE_SECONDS * 1_000L, player.duration)
        assertTrue(MediaItems.isWholePreview(player.currentMediaItem))
        assertEquals(listOf("whole Found"), asked.distinct())
    }

    @Test fun `one that can't be found plays its clip, asking only once`() {
        play("Lost")
        val entry = MediaItems.entryId(player.currentMediaItem!!)
        waitUntilReady()
        assertEquals(CLIP_SECONDS * 1_000L, player.duration)
        assertFalse(MediaItems.isWholePreview(player.currentMediaItem))
        assertEquals(entry, MediaItems.entryId(player.currentMediaItem!!))
        assertEquals(1, asked.count { it == "whole Lost" })
        assertEquals(1, fellBack)
        assertFalse(player.playWhenReady)
    }

    @Test fun `an older server plays clips`() {
        play("Found", features = emptyList())
        waitUntilReady()
        assertEquals(CLIP_SECONDS * 1_000L, player.duration)
        assertEquals(listOf("clip Found"), asked.distinct())
    }

    @Test fun `the next song is asked for ahead, and is its clip by the time it plays`() {
        play("Found", "Lost")
        wholePreviews.start()
        waitUntilReady()
        playSlowly()
        waitUntil("the next is a clip") { MediaItems.isClipOnly(player.getMediaItemAt(1)) }
        assertEquals(1, asked.count { it == "whole Lost buffer" })
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue(player.playWhenReady)
    }

    /** Radio's new songs have no clip. */
    private fun playRadio(vararg names: String) {
        play("Found")
        player.addMediaItems(
            names.mapIndexed { at, it ->
                val track = if (it == "Library") Track(key = "lib:$at", title = it, artist = "A", streamPath = "/library/stream/1/$at")
                else Track(key = "clip:$at", title = it, artist = "A", trackMbid = "id$at", previewUrl = "/api/previews?artistName=A&trackName=$it")
                MediaItems.build(track, app.api.value, MediaItems.options(app))
            },
        )
        wholePreviews.start()
        waitUntilReady()
        playSlowly()
    }

    /** Far enough in to ask for the next song, which on a busy computer could otherwise come before that is done. */
    private fun playSlowly() {
        player.setPlaybackSpeed(0.1f)
        player.seekTo(6_000)
        player.play()
    }

    private fun queue() = player.items().map { MediaItems.track(it)!!.title }

    @Test fun `a new song that can't be found leaves the queue before its turn`() {
        playRadio("Lost", "Library", "Lost")
        waitUntil("it is gone") { player.mediaItemCount == 3 }
        assertEquals(listOf("Found", "Library", "Lost"), queue())
        assertEquals(setOf("id0"), app.missingNewSongs.toSet())
        assertEquals(0, fellBack)
    }

    @Test fun `when none can be found the radio goes on with the Library`() {
        playRadio("Lost", "Lost", "Lost", "Library", "Found", "Library")
        waitUntil("only the Library is left") { player.mediaItemCount == 3 }
        assertEquals(listOf("Found", "Library", "Library"), queue())
    }

    @Test fun `new songs are only for a server that has them and a user who wants them`() {
        play("Found", features = listOf("radioNewSongs"))
        assertEquals(5, app.newSongEvery)
        app.store.updateSettings { it.copy(newSongEvery = NewSongs.OFF) }
        assertEquals(NewSongs.OFF, app.newSongEvery)
        app.store.updateSettings { it.copy(newSongEvery = 5) }
        play("Found", features = listOf("fullPreviews"))
        assertEquals(NewSongs.OFF, app.newSongEvery)
    }

    private companion object {
        const val WHOLE_SECONDS = 200
        const val CLIP_SECONDS = 30
    }
}
