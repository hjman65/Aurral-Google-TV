package com.aurral.tv.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.aurral.tv.MainActivity
import com.aurral.tv.aurralApp
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Executors

/**
 * Plays in the background and owns the media session, which gives the remote's
 * media keys, Google TV's now-playing card and the Assistant ("pause", "next")
 * control of playback.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private var reporter: PlaybackReporter? = null
    private var leveler: Leveler? = null
    private var remote: RemotePlayback? = null
    private lateinit var waitForServer: WaitForServer

    override fun onCreate() {
        super.onCreate()
        val app = aurralApp
        // Requests go through the app's client, which adds the session token for
        // the server's own origin only, so no URL carries it.
        val dataSource = OkHttpDataSource.Factory(app.http)
        player = ExoPlayer.Builder(this, ExactRenderersFactory(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        waitForServer = WaitForServer(app, player).also { it.start() }
        player.addListener(FormatFallback())
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                app.audioOutput = outputLabel(audioTrackConfig)
            }
        })

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_NOW_PLAYING, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val bitmapLoader = CacheBitmapLoader(
            DataSourceBitmapLoader.Builder(this)
                .setExecutorService(MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor()))
                .setDataSourceFactory(dataSource)
                .setMaximumOutputDimension(1024)
                .build(),
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setBitmapLoader(bitmapLoader)
            .setCallback(Callback())
            .build()
        // A new player starts with an empty queue.
        app.queueOrder.clear()
        reporter = PlaybackReporter(app, player).also { it.start() }
        leveler = Leveler(app, player).also { it.start() }
        remote = RemotePlayback(app, player).also { it.start() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        reporter?.stop()
        leveler?.stop()
        remote?.stop()
        waitForServer.stop()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private inner class Callback : MediaSession.Callback {
        /**
         * Any app on the TV can reach the session. The system (notifications,
         * Assistant, the remote's media keys) and this app get every command;
         * other apps get playback controls but can't put their own items in
         * the queue.
         */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (controller.packageName == packageName || controller.isTrusted) return super.onConnect(session, controller)
            val commands = MediaSession.ConnectionResult.DEFAULT_UNTRUSTED_PLAYER_COMMANDS.buildUpon()
                .remove(Player.COMMAND_SET_MEDIA_ITEM)
                .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_UNTRUSTED_SESSION_COMMANDS)
                .setAvailablePlayerCommands(commands)
                .build()
        }

        /** Items from the app's controller arrive without their URI; rebuild them for the current server. Others are dropped. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val app = aurralApp
            val api = app.api.value
            val options = MediaItems.options(app)
            val rebuilt = mediaItems.mapNotNull { item ->
                val track = MediaItems.track(item) ?: return@mapNotNull null
                MediaItems.build(track, api, options, MediaItems.isFlacCopy(item), MediaItems.isFromRadio(item), MediaItems.entryId(item))
            }
            return Futures.immediateFuture(rebuilt.toMutableList())
        }
    }

    /**
     * Some TVs have no decoder for a file's codec, ALAC most often. Aurral can
     * serve a FLAC copy instead, which every Android decoder plays. A lost
     * connection waits for the server. Anything else that fails skips to the
     * next song rather than stopping the music.
     */
    private inner class FormatFallback : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            if (!tracks.isEmpty && tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)) {
                useFlacCopy()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val decoding = error.errorCode in setOf(
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            )
            // First: a lost connection says nothing about the song or its conversion.
            if (waitForServer.handles(error)) return
            if (playOriginal()) return
            if (decoding && useFlacCopy()) return
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }

        /** A converted stream that failed plays the original file instead. */
        private fun playOriginal(): Boolean {
            val item = player.currentMediaItem ?: return false
            if (!MediaItems.isConverted(item)) return false
            val track = MediaItems.track(item) ?: return false
            MediaItems.conversionFailed = true
            val app = aurralApp
            val position = player.currentPosition
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                MediaItems.build(track, app.api.value, MediaItems.options(app), fromRadio = MediaItems.isFromRadio(item), entryId = MediaItems.entryId(item)),
            )
            player.seekTo(position)
            player.prepare()
            player.play()
            return true
        }

        private fun useFlacCopy(): Boolean {
            val item = player.currentMediaItem ?: return false
            val track = MediaItems.track(item) ?: return false
            val app = aurralApp
            if (track.streamPath == null || MediaItems.isFlacCopy(item)) return false
            if (app.store.session.value?.hasFeature("streamFlac") != true) return false
            val position = player.currentPosition
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                MediaItems.build(
                    track,
                    app.api.value,
                    MediaItems.options(app).copy(canConvertToFlac = true),
                    flacCopy = true,
                    fromRadio = MediaItems.isFromRadio(item),
                    entryId = MediaItems.entryId(item),
                ),
            )
            player.seekTo(position)
            player.prepare()
            player.play()
            return true
        }
    }
}
