package com.aurral.tv.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.Track

/**
 * A [Track] travels to the player as a MediaItem whose extras hold the track
 * itself, so the session can rebuild its stream URL from the current server
 * and the UI can read every field back.
 */
object MediaItems {
    private const val EXTRA_TRACK = "aurral.track"
    private const val EXTRA_FLAC = "aurral.flac"
    private const val EXTRA_RADIO = "aurral.radio"

    /** Codecs a TV's decoders usually can't play, which Aurral can convert to FLAC. */
    private val NEEDS_FLAC = setOf("alac", "ape", "wv", "wavpack", "dsf", "dff", "tta", "mpc", "wma", "aif", "aiff")

    fun build(
        track: Track,
        api: AurralApi?,
        canConvertToFlac: Boolean,
        flacCopy: Boolean = false,
        fromRadio: Boolean = false,
    ): MediaItem {
        val useFlac = track.streamPath != null && canConvertToFlac &&
            (flacCopy || track.format?.lowercase() in NEEDS_FLAC)
        val url = when {
            api == null -> null
            track.streamPath != null -> api.resolve(track.streamPath) + if (useFlac) "?format=flac" else ""
            else -> api.resolve(track.previewUrl)
        }
        val extras = Bundle().apply {
            putString(EXTRA_TRACK, AurralJson.encodeToString(Track.serializer(), track))
            putBoolean(EXTRA_FLAC, useFlac)
            putBoolean(EXTRA_RADIO, fromRadio)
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

    fun isFlacCopy(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getBoolean(EXTRA_FLAC) == true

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
