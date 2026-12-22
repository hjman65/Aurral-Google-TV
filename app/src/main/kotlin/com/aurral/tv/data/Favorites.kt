package com.aurral.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aurral.tv.core.AurralApi

/**
 * The signed-in user's starred songs, albums and artists, by the ids the
 * favorites API takes. Changes show at once and roll back if the server
 * refuses them.
 */
class Favorites {
    /** A set, since every song row on screen looks itself up. */
    private var ids by mutableStateOf(emptySet<String>())

    operator fun contains(id: String?): Boolean = id != null && id in ids

    suspend fun load(api: AurralApi) {
        runCatching { api.favoriteIds() }.onSuccess {
            ids = it
        }
    }

    /** Stars or unstars [id]. Returns the new state, or throws when the server refused. */
    suspend fun toggle(api: AurralApi, id: String): Boolean {
        val starred = id !in ids
        ids = if (starred) ids + id else ids - id
        try {
            api.setFavorite(listOf(id), starred)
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
