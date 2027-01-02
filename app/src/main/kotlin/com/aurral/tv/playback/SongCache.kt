package com.aurral.tv.playback

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import com.aurral.tv.AurralTvApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/**
 * Keeps the playing song and the next few on the TV, so the music carries on
 * while the server or the network is away. The player only reads what is
 * here; a single download at a time fills it, the playing song first.
 *
 * It starts empty each time playback does: a file Aurral has since replaced
 * keeps its address, and an old copy mustn't be mixed with the new one.
 */
@OptIn(UnstableApi::class)
class SongCache(private val app: AurralTvApp, private val server: DataSource.Factory) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val database = StandaloneDatabaseProvider(app)
    private var maxBytes = 0L

    /** Null when the TV has too little space to spare. */
    private val cache: SimpleCache? = open()

    /** Songs that are all here, or that can't be. */
    private val settled = HashSet<String>()

    private fun open(): SimpleCache? = runCatching {
        val folder = File(app.cacheDir, "songs")
        SimpleCache.delete(folder, database)
        // A quarter of what is free, so other apps keep room.
        maxBytes = (app.cacheDir.usableSpace / 4).coerceAtMost(MOST_BYTES)
        if (maxBytes < LEAST_BYTES) null else SimpleCache(folder, LeastRecentlyUsedCacheEvictor(maxBytes), database)
    }.getOrNull()

    private val on: Boolean get() = cache != null && app.store.settings.value.songsKeptAhead > 0

    /** What players read through: songs kept here, and the server for the rest. */
    val source: DataSource.Factory = run {
        val cached = cache?.let {
            CacheDataSource.Factory().setCache(it).setUpstreamDataSourceFactory(server)
                // Reads only. A player that also wrote would hold the song until it had
                // played, keeping the download below from running ahead of it.
                .setCacheWriteDataSinkFactory(null)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }
        DataSource.Factory { (if (on && cached != null) cached else server).createDataSource() }
    }

    /** [current] gives the player to keep ahead of, which changes with each crossfade. */
    fun start(current: () -> ExoPlayer) {
        val cache = cache ?: return
        val writer = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(server)
        scope.launch {
            while (isActive) {
                delay(1_000)
                val player = current()
                // The song being listened to has the connection to itself until it is well under way.
                if (!on || !player.isPlaying || player.totalBufferedDuration < WELL_UNDER_WAY_MS && player.isLoading) continue
                val url = nextToFetch(player, cache) ?: continue
                try {
                    fetch(writer, url)
                    settled += url
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The server's no won't change; anything else, such as a lost connection, is tried again.
                    if (e is HttpDataSource.InvalidResponseCodeException && e.responseCode in 400..499) settled += url
                    else delay(5_000)
                }
            }
        }
    }

    /** The first song not here yet, from the playing one on, while they all fit. */
    private fun nextToFetch(player: ExoPlayer, cache: SimpleCache): String? {
        val from = player.currentMediaItemIndex
        val until = (from + app.store.settings.value.songsKeptAhead).coerceAtMost(player.mediaItemCount - 1)
        var held = 0L
        for (index in from..until) {
            val url = urlOf(player.getMediaItemAt(index)) ?: continue
            if (url !in settled) return url
            held += cache.getCachedBytes(url, 0, Long.MAX_VALUE)
            // Fetching more would push out songs that are about to play.
            if (held > maxBytes * 6 / 10) return null
        }
        return null
    }

    /**
     * Not previews. A clip is short and from elsewhere, and a whole song may come
     * from another upload the next time, which mustn't be mixed with the first.
     */
    private fun urlOf(item: MediaItem): String? =
        item.localConfiguration?.uri?.toString()?.takeIf { MediaItems.track(item)?.streamPath != null }

    private suspend fun fetch(factory: CacheDataSource.Factory, url: String) {
        var tooBig = false
        lateinit var writer: CacheWriter
        writer = CacheWriter(factory.createDataSourceForDownloading(), DataSpec.Builder().setUri(url).build(), null) { _, cached, _ ->
            // One very long file mustn't push out everything else.
            if (cached > maxBytes / 2) {
                tooBig = true
                writer.cancel()
            }
        }
        val failure = suspendCancellableCoroutine<Throwable?> { waiting ->
            waiting.invokeOnCancellation { writer.cancel() }
            scope.launch(Dispatchers.IO) {
                val result = runCatching { writer.cache() }.exceptionOrNull()
                if (waiting.isActive) waiting.resume(result)
            }
        }
        if (failure != null && !tooBig) throw failure
    }

    /** Call after the players that read from it are released. */
    fun stop() {
        scope.cancel()
        runCatching { cache?.release() }
        runCatching { database.close() }
    }

    private companion object {
        const val MOST_BYTES = 1024L * 1024 * 1024
        const val LEAST_BYTES = 100L * 1024 * 1024
        const val WELL_UNDER_WAY_MS = 20_000L
    }
}
