package com.aurral.tv.data

import androidx.compose.runtime.mutableStateListOf
import com.aurral.tv.core.AurralApi

/**
 * The signed-in user's starred songs, albums and artists, by the ids the
 * favorites API takes. Changes show at once and roll back if the server
 * refuses them.
 */
class Favorites {
    private val ids = mutableStateListOf<String>()

    operator fun contains(id: String?): Boolean = id != null && id in ids

    suspend fun load(api: AurralApi) {
        runCatching { api.favoriteIds() }.onSuccess {
            ids.clear()
            ids.addAll(it)
        }
    }

    /** Stars or unstars [id]. Returns the new state, or throws when the server refused. */
    suspend fun toggle(api: AurralApi, id: String): Boolean {
        val starred = id !in ids
        if (starred) ids.add(id) else ids.remove(id)
        try {
            api.setFavorite(listOf(id), starred)
        } catch (e: Exception) {
            if (starred) ids.remove(id) else ids.add(id)
            throw e
        }
        return starred
    }

    fun clear() = ids.clear()
}
