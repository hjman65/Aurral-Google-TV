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
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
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

/** What a phone hears from the TV, and can do, while songs answer 503 though the live socket is up. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class RemotePlaybackWaitingTest {
    private inner class Failing : BaseDataSource(true) {
        override fun open(dataSpec: DataSpec): Long =
            throw HttpDataSource.InvalidResponseCodeException(503, null, null, emptyMap(), dataSpec, ByteArray(0))
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = -1
        override fun getUri(): Uri? = null
        override fun close() = Unit
    }

    /** The server's end of the socket, with a phone on it. */
    private class Phone : WebSocketListener() {
        val heard = CopyOnWriteArrayList<JsonObject>()
        @Volatile var socket: WebSocket? = null
        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
            webSocket.send("""{"type":"connected","clientId":"tv"}""")
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            heard += AurralJson.parseToJsonElement(text).jsonObject
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }

        fun ask(command: String) =
            socket!!.send("""{"channel":"player-connect","type":"player_command","requestId":"1","fromClientId":"phone","command":{"type":"$command"}}""")

        private fun last(type: String) = heard.lastOrNull { (it["type"] as? JsonPrimitive)?.content == type }
        val answered get() = last("player_command_result") != null
        fun state(name: String) = (last("player_state")?.get("state")?.jsonObject?.get(name) as? JsonPrimitive)?.content
    }

    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val phone = Phone()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath == "/ws") MockResponse.Builder().webSocketUpgrade(phone).build() else MockResponse(code = 503)
        }
    }
    private val player = ExoPlayer.Builder(app)
        .setMediaSourceFactory(ProgressiveMediaSource.Factory { Failing() }.setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0)))
        .build()
    private val waitForServer = WaitForServer(app, player)
    private val remote = RemotePlayback(app, player)

    @Before fun playThroughAServerThatFails() {
        server.start()
        app.signIn(Session(server.url("/").toString().trimEnd('/'), token = "t", user = User(1, "ana")))
        waitForServer.start()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                waitForServer.handles(error)
            }
        })
        remote.start()
        waitUntil("the phone is connected") { phone.state("isPlaying") != null }
        player.setMediaItem(MediaItem.fromUri("https://aurral.example/1"))
        player.prepare()
        player.play()
        waitUntil("the song failed") { player.playerError != null }
        settle()
    }

    @After fun close() {
        remote.stop()
        waitForServer.stop()
        player.release()
        server.close()
    }

    /** Lets messages reach the phone, without the clock reaching the next check of the server. */
    private fun settle() = repeat(20) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(10)
    }

    private fun waitUntil(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!done()) {
            if (System.nanoTime() > end) throw AssertionError("Not in time: $what. The phone heard ${phone.heard.lastOrNull()}")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    @Test fun `it hears that the TV is waiting, not that the song can't play`() {
        assertTrue(app.waitingForServer.value)
        assertEquals("Waiting for your server.", phone.state("playbackError"))
        assertEquals("true", phone.state("isLoading"))
        assertEquals("true", phone.state("isStarting"))
    }

    @Test fun `its play and pause button pauses, as the TV's own does`() {
        phone.ask("toggle_play_pause")
        waitUntil("the TV answered") { phone.answered }
        settle()
        assertFalse(player.playWhenReady)
        assertFalse(app.waitingForServer.value)
        assertEquals("false", phone.state("isLoading"))
        assertEquals("Couldn't reach your server.", phone.state("playbackError"))
    }

    @Test fun `play tries again at once`() {
        phone.ask("play")
        waitUntil("the TV answered") { phone.answered }
        assertTrue(player.playWhenReady)
    }
}
