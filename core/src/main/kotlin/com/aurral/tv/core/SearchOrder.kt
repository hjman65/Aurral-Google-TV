package com.aurral.tv.core

import java.text.Normalizer

private val MARKS = Regex("\\p{M}+")
private val APOSTROPHES = Regex("['’]")
private val BETWEEN_WORDS = Regex("[^\\p{L}\\p{N}]+")

private fun words(text: String): List<String> =
    Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").lowercase().replace(APOSTROPHES, "")
        .split(BETWEEN_WORDS).filter { it.isNotEmpty() }

/** Whether every word of [query] starts a word of the song's title or artist, in any order. */
private fun CatalogTrack.hasAll(query: List<String>): Boolean {
    val own = words("$title $artistName")
    return query.all { word -> own.any { it.startsWith(word) } }
}

/**
 * The songs to show for [query], from what Aurral's catalogue [found] and what its [wider]
 * search did. The catalogue can miss a song over the order of the words, so the wider search
 * adds those with all of them. Songs whose title and artist were typed come first.
 * All [limit] of the catalogue's stay when the wider search adds to them.
 */
fun songsFor(query: String, found: List<CatalogTrack>, wider: List<CatalogTrack> = emptyList(), limit: Int = 8): List<CatalogTrack> {
    val asked = words(query)
    fun rank(song: CatalogTrack) = when {
        !song.hasAll(asked) -> 2
        words(song.title).let { it.isNotEmpty() && asked.containsAll(it) } -> 0
        else -> 1
    }
    fun name(song: CatalogTrack) = words(song.title) to words(song.artistName)
    val first = found.filter { !it.inLibrary }.sortedBy(::rank).take(limit)
    val ids = found.mapTo(HashSet()) { it.id }
    val names = found.mapTo(HashSet(), ::name)
    // MusicBrainz lists a song once for each of its recordings.
    val added = wider.filter { !it.inLibrary && it.id !in ids && it.hasAll(asked) && names.add(name(it)) }
    return (first + added.sortedBy(::rank).take(limit)).sortedBy(::rank)
}
