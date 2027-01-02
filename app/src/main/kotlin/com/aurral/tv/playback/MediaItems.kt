package com.aurral.tv.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.Track
import com.aurral.tv.core.wholePreviewPath
import java.util.UUID

/**
 * A [Track] travels to the player as a MediaItem whose extras hold the track
 * itself, so the session can rebuild its stream URL from the current server
 * and the UI can read every field back.
 */
object MediaItems {
    private const val EXTRA_TRACK = "aurral.track"
    private const val EXTRA_FLAC = "aurral.flac"
    private const val EXTRA_RADIO = "aurral.radio"
    private const val EXTRA_CONVERTED = "aurral.converted"
    private const val EXTRA_ENTRY = "aurral.entry"
    private const val EXTRA_WHOLE = "aurral.whole"
    private const val EXTRA_CLIP = "aurral.clip"

    /**
     * Set when Aurral failed to convert a stream, as a server without ffmpeg
     * does; songs then play as they are until the app restarts.
     */
    @Volatile var conversionFailed = false

    /** Codecs a TV's decoders usually can't play, which Aurral can convert to FLAC. */
    private val NEEDS_FLAC = setOf("alac", "ape", "wv", "wavpack", "dsf", "dff", "tta", "mpc", "wma", "aif", "aiff")

    private val LOSSLESS = setOf("flac", "wav", "alac", "aif", "aiff")

    /** What the server can convert, and what this TV asked for in Settings. */
    data class StreamOptions(
        val canConvertToFlac: Boolean,
        /** `mp3`, `aac` or `opus` when the server transcodes and the listener chose one. */
        val format: String? = null,
        val kbps: Int = 256,
        /** Whether the server plays the whole of songs the Library doesn't have. */
        val wholePreviews: Boolean = false,
    )

    fun options(app: AurralTvApp): StreamOptions {
        val session = app.store.session.value
        val settings = app.store.settings.value
        val transcodes = session?.hasFeature("streamTranscoding") == true
        return StreamOptions(
            canConvertToFlac = session?.hasFeature("streamFlac") == true,
            format = settings.streamFormat?.takeIf { transcodes && it in TRANSCODE_FORMATS && !conversionFailed },
            // Opus takes at most 256 kbps.
            kbps = if (settings.streamFormat == "opus") settings.streamKbps.coerceAtMost(256) else settings.streamKbps,
            wholePreviews = session?.hasFeature("fullPreviews") == true,
        )
    }

    val TRANSCODE_FORMATS = listOf("mp3", "aac", "opus")

    /** The routes Aurral transcodes: Library and playlist streams. */
    private val TRANSCODABLE = Regex("^/(?:library/(?:file-)?stream/[^/?#]+/[^/?#]+|playlists/stream/[^/?#]+)\$")

    // A FLAC copy asked for after a failure wins; then the chosen quality; then
    // a FLAC copy for a codec TVs can't decode.
    internal fun usesFlacCopy(track: Track, options: StreamOptions, flacCopy: Boolean): Boolean =
        track.streamPath != null && options.canConvertToFlac &&
            (flacCopy || (options.format == null && track.format?.lowercase() in NEEDS_FLAC))

    internal fun transcodes(track: Track, options: StreamOptions, flacCopy: Boolean): Boolean {
        val stream = track.streamPath ?: return false
        return !usesFlacCopy(track, options, flacCopy) && options.format != null && TRANSCODABLE.matches(stream)
    }

    /**
     * What the TV receives for [track], such as `FLAC 24/96 · 2847 kbps`, or the
     * format Aurral converts it to. Null for previews and when nothing is known.
     */
    fun qualityLabel(track: Track, options: StreamOptions, flacCopy: Boolean = false): String? = when {
        track.streamPath == null -> null
        transcodes(track, options, flacCopy) -> "${options.format!!.uppercase()} · ${options.kbps} kbps"
        usesFlacCopy(track, options, flacCopy) -> "FLAC · converted from ${track.format?.uppercase() ?: "the original"}"
        else -> listOfNotNull(
            track.format?.takeIf { it.isNotBlank() }?.uppercase()?.let { listOfNotNull(it, resolution(track)).joinToString(" ") },
            track.bitrateKbps?.let { "$it kbps" },
        ).joinToString(" · ").ifBlank { null }
    }

    /** Bit depth and sample rate as music is sold by, such as `24/96` or `16/44.1`. Null for lossy files, which have no bit depth. */
    private fun resolution(track: Track): String? {
        val bits = track.bitDepth?.takeIf { track.format?.lowercase() in LOSSLESS } ?: return null
        val hz = track.sampleRateHz ?: return "$bits-bit"
        return "$bits/" + (hz / 1000.0).toBigDecimal().stripTrailingZeros().toPlainString()
    }

    fun build(
        track: Track,
        api: AurralApi?,
        options: StreamOptions,
        flacCopy: Boolean = false,
        fromRadio: Boolean = false,
        entryId: String = UUID.randomUUID().toString(),
        /** Plays a preview's clip, as once the server has said it can't find the whole song. */
        clipOnly: Boolean = false,
    ): MediaItem {
        val stream = track.streamPath
        val useFlac = usesFlacCopy(track, options, flacCopy)
        val transcode = transcodes(track, options, flacCopy)
        val whole = if (options.wholePreviews && !clipOnly) track.wholePreviewPath() else null
        val url = when {
            api == null -> null
            stream != null -> api.resolve(stream) + when {
                useFlac -> (if ('?' in stream) "&" else "?") + "format=flac"
                transcode -> "?format=${options.format}&maxBitRate=${options.kbps}"
                else -> ""
            }
            else -> api.resolve(whole ?: track.previewUrl)
        }
        val extras = Bundle().apply {
            putString(EXTRA_TRACK, AurralJson.encodeToString(Track.serializer(), track))
            putBoolean(EXTRA_FLAC, useFlac)
            putBoolean(EXTRA_RADIO, fromRadio)
            putBoolean(EXTRA_CONVERTED, transcode)
            putString(EXTRA_ENTRY, entryId)
            putBoolean(EXTRA_WHOLE, whole != null)
            putBoolean(EXTRA_CLIP, clipOnly)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(artworkUrl(api, track.artworkUrl, 512)?.let(Uri::parse))
            .setDurationMs(track.durationMs)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(track.key)
            .setUri(url)
            .setMediaMetadata(metadata)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(url?.let(Uri::parse)).setExtras(extras).build())
            .build()
    }

    fun track(item: MediaItem?): Track? {
        val json = item?.mediaMetadata?.extras?.getString(EXTRA_TRACK)
            ?: item?.requestMetadata?.extras?.getString(EXTRA_TRACK)
            ?: return null
        return runCatching { AurralJson.decodeFromString(Track.serializer(), json) }.getOrNull()
    }

    /**
     * Names one entry of the queue, for a remote player's commands and to put
     * a shuffled queue back in order. A song queued twice has two.
     */
    fun entryId(item: MediaItem): String =
        item.mediaMetadata.extras?.getString(EXTRA_ENTRY) ?: item.mediaId

    fun isFlacCopy(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getBoolean(EXTRA_FLAC) == true

    fun isConverted(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getBoolean(EXTRA_CONVERTED) == true

    /** Whether it is a preview that plays the whole song. */
    fun isWholePreview(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getBoolean(EXTRA_WHOLE) == true

    /** Whether it is a preview whose whole song couldn't be had. */
    fun isClipOnly(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getBoolean(EXTRA_CLIP) == true

    fun isFromRadio(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getBoolean(EXTRA_RADIO) == true
}

/**
 * An absolute artwork URL sized for [width]. Library covers resize on the
 * server, which keeps a TV's memory for the next screen.
 */
fun artworkUrl(api: AurralApi?, path: String?, width: Int): String? {
    val url = api?.resolve(path) ?: return path?.takeIf { it.startsWith("http") }
    val resizable = url.contains("/api/library/") || url.contains("/api/playlists/artwork/") ||
        url.contains("/api/discover/playlists/")
    if (!resizable || url.contains("w=")) return url
    val size = when {
        width <= 128 -> 128
        width <= 256 -> 256
        else -> 512
    }
    return url + (if ('?' in url) "&" else "?") + "w=$size"
}
