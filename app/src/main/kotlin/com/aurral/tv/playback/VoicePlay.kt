package com.aurral.tv.playback

import android.os.Bundle
import android.provider.MediaStore
import com.aurral.tv.core.VoiceKind
import com.aurral.tv.core.VoiceRequest

/**
 * What the Assistant asks for. It sends the words, and when it understood
 * them also says whether they name an artist, album, song or playlist.
 */
@Suppress("DEPRECATION") // The playlist names in MediaStore; the Assistant still sends them.
fun voiceRequestOf(query: String?, extras: Bundle?): VoiceRequest {
    fun extra(name: String) = extras?.getString(name)?.trim()?.takeIf { it.isNotEmpty() }
    val words = query.orEmpty()
    val artist = extra(MediaStore.EXTRA_MEDIA_ARTIST)
    fun named(name: String, by: String?, kind: VoiceKind) = VoiceRequest(name, by, kind, spoken = words.ifBlank { name })
    return when (extra(MediaStore.EXTRA_MEDIA_FOCUS)) {
        MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> artist?.let { named(it, null, VoiceKind.ARTIST) }
        MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> extra(MediaStore.EXTRA_MEDIA_ALBUM)?.let { named(it, artist, VoiceKind.ALBUM) }
        MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE -> extra(MediaStore.EXTRA_MEDIA_PLAYLIST)?.let { named(it, null, VoiceKind.PLAYLIST) }
        MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE -> extra(MediaStore.EXTRA_MEDIA_GENRE)?.let { named(it, null, VoiceKind.GENRE) }
        MediaStore.Audio.Media.ENTRY_CONTENT_TYPE -> extra(MediaStore.EXTRA_MEDIA_TITLE)?.let { named(it, artist, VoiceKind.SONG) }
        else -> null
    } ?: VoiceRequest.parse(words) ?: VoiceRequest.of(words)
}
