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
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.VoiceRequest
import com.aurral.tv.core.VoiceResult
import com.aurral.tv.core.findToPlay
import com.aurral.tv.core.toTrack
import com.aurral.tv.ui.screens.yourRadio
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    private var crossfade: Crossfade? = null
    private lateinit var songs: SongCache
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var waitForServer: WaitForServer
    private lateinit var failedSongs: FailedSongs
    private val fallback = FormatFallback()
    /** What each player hands to Android. The next song's starts before that song is the current one. */
    private val outputs = HashMap<ExoPlayer, String>()
    private lateinit var wholePreviews: WholePreviews

    override fun onCreate() {
        super.onCreate()
        val app = aurralApp
        // Requests go through the app's client, which adds the session token for
        // the server's own origin only, so no URL carries it.
        val dataSource = OkHttpDataSource.Factory(app.http)
        songs = SongCache(app, dataSource)
        player = newPlayer(ownsFocus = true)
        waitForServer = WaitForServer(app, player).also { it.start() }
        failedSongs = FailedSongs(player) { problems -> app.toaster.show(SongProblem.whyStopped(problems)) }.also { it.start() }
        player.addListener(fallback)

        val mix = VolumeMix(player)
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
        val leveler = Leveler(app, player, mix).also { it.start() }
        this.leveler = leveler
        crossfade = Crossfade(
            app, player, mix, leveler,
            newPlayer = { newPlayer(ownsFocus = false) },
            setOwnsFocus = { player, owns -> player.setAudioAttributes(MUSIC, owns) },
            switchTo = ::switchTo,
        ).also { it.start() }
        songs.start { player }
        wholePreviews = WholePreviews(app) { player }.also { it.start() }
        remote = RemotePlayback(app, player).also { it.start() }
    }

    /** The first player, or one for the next song in a crossfade, which gets audio focus once it takes over. */
    private fun newPlayer(ownsFocus: Boolean): ExoPlayer {
        val made = ExoPlayer.Builder(this, ExactRenderersFactory(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(songs.source).setLoadErrorHandlingPolicy(WholePreviews.RetryPolicy()))
            .setAudioAttributes(MUSIC, ownsFocus)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        made.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                val label = outputLabel(audioTrackConfig)
                outputs[made] = label
                if (made === player) aurralApp.audioOutput = label
            }

            override fun onPlayerReleased(eventTime: AnalyticsListener.EventTime) {
                outputs.remove(made)
            }
        })
        return made
    }

    /** Has everything follow [next], which a crossfade has given the queue and started on its next song. */
    private fun switchTo(next: ExoPlayer) {
        player.removeListener(fallback)
        player = next
        next.addListener(fallback)
        waitForServer.moveTo(next)
        failedSongs.moveTo(next)
        session?.player = next
        reporter?.moveTo(next)
        remote?.moveTo(next)
        outputs[next]?.let { aurralApp.audioOutput = it }
    }

    private companion object {
        val MUSIC: AudioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        reporter?.stop()
        crossfade?.stop()
        leveler?.stop()
        remote?.stop()
        waitForServer.stop()
        failedSongs.stop()
        wholePreviews.stop()
        session?.run {
            player.release()
            release()
        }
        songs.stop()
        scope.cancel()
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
            // "Play …" from the Assistant arrives as a search, not a song.
            mediaItems.singleOrNull()?.requestMetadata?.takeIf { it.searchQuery != null }?.let { asked ->
                return search(voiceRequestOf(asked.searchQuery, asked.extras))
            }
            val options = MediaItems.options(app)
            val rebuilt = mediaItems.mapNotNull { item ->
                val track = MediaItems.track(item) ?: return@mapNotNull null
                MediaItems.build(track, api, options, MediaItems.isFlacCopy(item), MediaItems.isFromRadio(item), MediaItems.entryId(item), MediaItems.isClipOnly(item))
            }
            return Futures.immediateFuture(rebuilt.toMutableList())
        }
    }

    /** Songs for a spoken request; none leaves the queue as it is. */
    private fun search(request: VoiceRequest): ListenableFuture<MutableList<MediaItem>> {
        val app = aurralApp
        val api = app.api.value ?: return Futures.immediateFailedFuture(IllegalStateException("Signed out"))
        val found = SettableFuture.create<MutableList<MediaItem>>()
        scope.launch {
            try {
                val result = when {
                    !request.isAnything -> api.findToPlay(request)
                    request.shuffle -> LibrarySource().let { all -> VoiceResult("", api.randomLibraryTracks(all).map { it.toTrack() }, all) }
                    else -> VoiceResult("", yourRadio(api, app.newSongEvery))
                }
                val playable = result?.tracks.orEmpty().filter { it.isPlayable }
                if (playable.isEmpty()) {
                    found.setException(NoSuchElementException("Nothing matches"))
                } else {
                    val options = MediaItems.options(app)
                    val items = playable.map { MediaItems.build(it, api, options) }
                    app.queueOrder.started(items, request.shuffle, source = result?.source)
                    found.set((if (request.shuffle) items.shuffled() else items).toMutableList())
                }
            } catch (e: Exception) {
                found.setException(e)
            }
        }
        return found
    }

    /**
     * Some TVs have no decoder for a file's codec, ALAC most often. Aurral can
     * serve a FLAC copy instead, which every Android decoder plays. A lost
     * connection waits for the server. Anything else that fails skips to the
     * next song rather than stopping the music, unless several in a row do.
     * None of this calls play(), so a paused queue stays paused.
     */
    private inner class FormatFallback : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            if (!tracks.isEmpty && tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)) {
                useFlacCopy()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val problem = SongProblem.of(error, MediaItems.track(player.currentMediaItem)?.isPreview == true)
            // The screen gets the error without what caused it, so it is told here.
            aurralApp.songProblem = problem
            aurralApp.failedEntry = player.currentMediaItem?.let(MediaItems::entryId)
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
            if (wholePreviews.playClip()) return
            if (playOriginal()) return
            if (decoding && useFlacCopy()) return
            val song = MediaItems.track(player.currentMediaItem)
            if (problem == SongProblem.NO_PREVIEW) wholePreviews.currentMissed()
            val skipped = failedSongs.skip(problem)
            if (skipped && song != null) aurralApp.toaster.show("Skipped “${song.title}”. ${problem.song}")
            aurralApp.noteProblem(if (skipped) "${problem.song} Skipped it." else "${problem.song} The music stopped here.", song)
        }

        /** A converted stream that failed plays the original file instead. */
        private fun playOriginal(): Boolean {
            val item = player.currentMediaItem ?: return false
            if (!MediaItems.isConverted(item)) return false
            val track = MediaItems.track(item) ?: return false
            MediaItems.conversionFailed = true
            val app = aurralApp
            app.noteProblem("Your server couldn't convert it. Played the original file.", track)
            val position = player.currentPosition
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                MediaItems.build(track, app.api.value, MediaItems.options(app), fromRadio = MediaItems.isFromRadio(item), entryId = MediaItems.entryId(item)),
            )
            player.seekTo(position)
            player.prepare()
            return true
        }

        private fun useFlacCopy(): Boolean {
            val item = player.currentMediaItem ?: return false
            val track = MediaItems.track(item) ?: return false
            val app = aurralApp
            if (track.streamPath == null || MediaItems.isFlacCopy(item)) return false
            if (app.store.session.value?.hasFeature("streamFlac") != true) return false
            app.noteProblem("This TV couldn't play the file. Played Aurral's FLAC copy.", track)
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
            return true
        }
    }
}
