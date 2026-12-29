package com.aurral.tv.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Holds the queue's place when the server stops answering. The next song
 * would fail the same way, and the one after that, so the player waits where
 * it is and carries on from there once the server is back.
 */
@OptIn(UnstableApi::class)
class WaitForServer(private val app: AurralTvApp, private var player: Player) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var waiting: Job? = null

    /** Where a song last lost its connection, and how often it has there. */
    private var entry: String? = null
    private var position = 0L
    private var losses = 0

    fun start() = player.addListener(this)

    fun stop() {
        player.removeListener(this)
        end()
        scope.cancel()
    }

    fun moveTo(next: Player) {
        player.removeListener(this)
        end()
        player = next
        next.addListener(this)
    }

    /**
     * Takes on [error] if the connection was lost. False for any other, and
     * for a song that keeps failing in one place though the server answers.
     */
    fun handles(error: PlaybackException): Boolean {
        if (!isConnectionLost(error)) return false
        val item = player.currentMediaItem ?: return false
        val id = MediaItems.entryId(item)
        val stuck = id == entry && player.currentPosition - position < 5_000
        losses = if (stuck) losses + 1 else 1
        entry = id
        position = player.currentPosition
        if (losses > MOST_LOSSES) {
            losses = 0
            return false
        }
        // Paused, it stays where it is until someone presses play.
        if (player.playWhenReady) hold()
        return true
    }

    private fun hold() {
        waiting?.cancel()
        app.waitingForServer.value = true
        app.noteProblem("Lost the connection to your server. Waited for it to come back.")
        val since = SystemClock.elapsedRealtime()
        waiting = scope.launch {
            delay(1_000)
            while (!answers()) {
                // Losing the server says nothing about the song.
                losses = 0
                if (SystemClock.elapsedRealtime() - since > GIVE_UP_MS) {
                    // Music starting by itself hours later would startle whoever is there.
                    app.noteProblem("Your server stayed away for ${GIVE_UP_MS / 60_000} minutes, so the music was paused.")
                    player.pause()
                    return@launch
                }
                delay(5_000)
            }
            player.prepare()
        }
    }

    /** Whether the server is up. A proxy saying it can't reach Aurral means it isn't. */
    private suspend fun answers(): Boolean = try {
        app.api.value?.bootstrap()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        (e as? ApiException)?.status.let { it != 0 && it !in GATEWAY_ERRORS }
    }

    /** Anything else that happens to the player, such as a pause, another queue or a retry, ends the wait. */
    override fun onEvents(player: Player, events: Player.Events) {
        if (waiting != null && (player.playbackState != Player.STATE_IDLE || !player.playWhenReady || player.mediaItemCount == 0)) end()
    }

    private fun end() {
        app.waitingForServer.value = false
        waiting?.cancel()
        waiting = null
    }

    companion object {
        private const val MOST_LOSSES = 3
        private const val GIVE_UP_MS = 10 * 60_000L
        private val GATEWAY_ERRORS = setOf(502, 503, 504)

        /** Whether [error] is about the server, or the way to it, rather than the song. */
        fun isConnectionLost(error: PlaybackException): Boolean = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> true
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode in GATEWAY_ERRORS
            else -> false
        }
    }
}
