package com.aurral.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.Track
import com.aurral.tv.core.savedSongId

/**
 * The signed-in user's starred songs, albums and artists, by the ids the
 * favorites API takes. Changes show at once and roll back if the server
 * refuses them.
 */
class Favorites {
    /** A set, since every song row on screen looks itself up. */
    private var ids by mutableStateOf(emptySet<String>())

    operator fun contains(id: String?): Boolean = id != null && id in ids

    /** A song the Library doesn't have can be a favorite by its recording, or by its place in a flow or playlist. */
    operator fun contains(track: Track): Boolean = track.favoriteId in this || track.savedSongId in this

    suspend fun load(api: AurralApi) {
        runCatching { api.favoriteIds() }.onSuccess {
            ids = it
        }
    }

    /**
     * Stars or unstars [id], which is [saved]'s when that is a song the Library doesn't have. Returns the new state, or throws when the server refused.
     * With [leaving], an unstarred one is shown so only once the server has done it, after that is called: its row goes away then.
     */
    suspend fun toggle(api: AurralApi, id: String, saved: Track? = null, leaving: (() -> Unit)? = null): Boolean {
        val starred = id !in ids
        if (!starred && leaving != null) {
            if (saved != null) api.setSavedFavorite(saved, false) else api.setFavorite(listOf(id), false)
            leaving()
            ids = ids - id
            return false
        }
        ids = if (starred) ids + id else ids - id
        try {
            if (saved != null) api.setSavedFavorite(saved, starred) else api.setFavorite(listOf(id), starred)
        } catch (e: Exception) {
            ids = if (starred) ids - id else ids + id
            throw e
        }
        return starred
    }

    fun clear() {
        ids = emptySet()
    }
}
