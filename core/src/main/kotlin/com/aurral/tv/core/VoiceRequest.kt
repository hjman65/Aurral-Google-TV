package com.aurral.tv.core

import java.text.Normalizer

/** What a spoken request names, when it says. */
enum class VoiceKind { ANY, SONG, ALBUM, ARTIST, PLAYLIST, GENRE }

/**
 * A request to play something, from the remote's microphone or from the
 * Assistant ("play Kid A by Radiohead on Aurral TV").
 */
data class VoiceRequest(
    /** What to look for. Blank asks for music without saying which. */
    val name: String,
    val by: String? = null,
    val kind: VoiceKind = VoiceKind.ANY,
    val shuffle: Boolean = false,
    /** Everything that was said to look for, to search with when nothing matches. */
    val spoken: String = name,
) {
    val isAnything: Boolean get() = name.isBlank()

    companion object {
        private val PLAY = Regex("^(?:please )?(play|shuffle|listen to|put on)\\b\\s*", RegexOption.IGNORE_CASE)
        private val APP = Regex("\\s*\\b(?:on|in|with|using) (?:aurral|aural|oral)(?: tv)?$", RegexOption.IGNORE_CASE)
        private val ANYTHING = setOf("", "music", "some music", "something", "anything", "songs", "some songs", "my music", "my library")

        /** What someone said into Search: a request to play when it starts with "play" or the like, otherwise null, to search for. */
        fun parse(said: String): VoiceRequest? {
            val text = said.trim().trimEnd('.', '!', '?')
            val verb = PLAY.find(text) ?: return null
            return of(text.substring(verb.range.last + 1), shuffle = verb.groupValues[1].equals("shuffle", ignoreCase = true))
        }

        /** Reads what to play out of [words], which leave out "play". */
        fun of(words: String, shuffle: Boolean = false): VoiceRequest {
            val text = words.trim().replace(APP, "").trim()
            if (text.lowercase() in ANYTHING) return VoiceRequest("", shuffle = shuffle, spoken = "")

            fun after(pattern: String): String? =
                Regex("^(?:the |my |some )?(?:$pattern) (.+)$", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)

            after("songs by|music by|music from|artist|band")?.let { return VoiceRequest(it, kind = VoiceKind.ARTIST, shuffle = shuffle, spoken = it) }
            after("genre")?.let { return VoiceRequest(it, kind = VoiceKind.GENRE, shuffle = shuffle, spoken = it) }
            after("playlist")?.let { return VoiceRequest(it, kind = VoiceKind.PLAYLIST, shuffle = shuffle, spoken = it) }
            Regex("^(?:the |my )?(.+) playlist$", RegexOption.IGNORE_CASE).find(text)?.let {
                val name = it.groupValues[1]
                return VoiceRequest(name, kind = VoiceKind.PLAYLIST, shuffle = shuffle, spoken = name)
            }
            val (kind, rest) = after("album|record")?.let { VoiceKind.ALBUM to it }
                ?: after("song|track")?.let { VoiceKind.SONG to it }
                ?: (VoiceKind.ANY to text)
            // The last "by" names the artist; "Stand by Me" has one too, which the search below allows for.
            val by = rest.lastIndexOf(" by ", ignoreCase = true)
            return if (by > 0) VoiceRequest(rest.take(by).trim(), rest.substring(by + 4).trim(), kind, shuffle, rest)
            else VoiceRequest(rest, null, kind, shuffle, rest)
        }
    }
}

/** The one thing in the Library a request means. */
sealed interface VoiceMatch {
    data class Artist(val artist: LibrarySearchArtist) : VoiceMatch
    data class Album(val album: LibrarySearchAlbum) : VoiceMatch
    /** The songs to play, the one asked for first. */
    data class Song(val track: LibrarySearchTrack) : VoiceMatch
    data class Playlist(val playlist: LibrarySearchPlaylist) : VoiceMatch
}

/** Lower case without accents or punctuation, since speech has neither: "Beyoncé" and "AC/DC" become "beyonce" and "ac dc". */
fun spokenForm(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace("&", " and ")
        .replace(Regex("['’]"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .removePrefix("the ")

/** How well [candidate] fits what was asked: 3 the same, 2 begins with it (as "OK Computer OKNOTOK" does), 1 has its words, 0 not at all. */
private fun fit(asked: String, candidate: String): Int {
    val a = spokenForm(asked)
    val c = spokenForm(candidate)
    return when {
        a.isEmpty() || c.isEmpty() -> 0
        a == c || a.replace(" ", "") == c.replace(" ", "") -> 3
        c.startsWith("$a ") -> 2
        c.split(' ').containsAll(a.split(' ')) -> 1
        else -> 0
    }
}

/**
 * Picks what [request] means from what the Library's search [found], or null
 * when nothing fits. The closest name wins; between equals, an artist comes
 * before a playlist, a song and an album.
 */
fun pickMatch(request: VoiceRequest, found: LibrarySearch): VoiceMatch? {
    fun allows(kind: VoiceKind) = request.kind == VoiceKind.ANY || request.kind == kind
    fun byFits(artist: String) = request.by == null || fit(request.by, artist) > 0

    val choices = buildList {
        if (allows(VoiceKind.ARTIST) && request.by == null) found.artists.forEach { add(fit(request.name, it.name) to VoiceMatch.Artist(it)) }
        if (allows(VoiceKind.PLAYLIST) && request.by == null) found.playlists.forEach { add(fit(request.name, it.name) to VoiceMatch.Playlist(it)) }
        if (allows(VoiceKind.SONG)) {
            found.tracks.filter { it.streamPath != null && byFits(it.artistName) }.forEach { add(fit(request.name, it.title) to VoiceMatch.Song(it)) }
        }
        if (allows(VoiceKind.ALBUM)) {
            found.albums.filter { byFits(it.artistName) }.forEach { add(fit(request.name, it.title) to VoiceMatch.Album(it)) }
        }
    }
    // maxByOrNull keeps the first of equals, which is the order above and then the server's.
    return choices.filter { it.first > 0 }.maxByOrNull { it.first }?.second
}

/** What to play for a request, and what to call it on screen. [source] says what part of the Library it is only some of. */
data class VoiceResult(val label: String, val tracks: List<Track>, val source: LibrarySource? = null)

/** Finds what [request] asks for in the Library and loads its songs. Null when the Library has nothing like it. */
suspend fun AurralApi.findToPlay(request: VoiceRequest): VoiceResult? {
    if (request.isAnything) return null
    if (request.kind == VoiceKind.GENRE) return genre(request.name)

    var match = pickMatch(request, searchLibrary(request.name))
    // "Stand by Me" isn't "Stand" by an artist called Me.
    if (match == null && request.by != null) {
        match = pickMatch(request.copy(name = request.spoken, by = null), searchLibrary(request.spoken))
    }
    val result = when (match) {
        is VoiceMatch.Artist -> {
            val artist = match.artist
            VoiceResult(artist.name, artistQueue(if (artist.hasMbid) artist.id else artist.libraryId).map { it.toTrack() })
        }
        is VoiceMatch.Album -> VoiceResult(match.album.title, albumTracks(match.album.libraryId).map { it.toTrack(albumId = match.album.libraryId).copy(album = match.album.title) })
        is VoiceMatch.Song -> VoiceResult(match.track.title, listOf(match.track.toTrack()))
        is VoiceMatch.Playlist -> VoiceResult(match.playlist.name, playlistJobs(match.playlist.id).map { it.toTrack() })
        null -> if (request.kind == VoiceKind.ANY && request.by == null) genre(request.name) else null
    }
    return result?.copy(tracks = result.tracks.filter { it.isPlayable })?.takeIf { it.tracks.isNotEmpty() }
}

private suspend fun AurralApi.genre(name: String): VoiceResult? {
    val asked = spokenForm(name).removeSuffix(" music")
    val genre = library("genres", pageSize = 100, query = asked).genres.firstOrNull { spokenForm(it.name) == asked } ?: return null
    val source = LibrarySource(genre = genre.name)
    val tracks = randomLibraryTracks(source).map { it.toTrack() }.filter { it.isPlayable }
    return VoiceResult(genre.name, tracks, source).takeIf { tracks.isNotEmpty() }
}
