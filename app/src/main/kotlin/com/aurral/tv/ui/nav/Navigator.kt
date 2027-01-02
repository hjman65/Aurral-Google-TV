package com.aurral.tv.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.aurral.tv.core.AurralJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Every screen the app can show. Top-level screens sit in the side menu. */
@Serializable
sealed interface Route {
    @Serializable data object Home : Route
    @Serializable data object Search : Route
    @Serializable data object Library : Route
    @Serializable data object Discover : Route
    @Serializable data object Activity : Route
    @Serializable data object Settings : Route
    @Serializable data object NowPlaying : Route

    /** A Library album by its id, or any album by its release group, which may not be in the Library. */
    @Serializable
    data class Album(
        val albumId: String? = null,
        val releaseGroupMbid: String? = null,
        val title: String = "",
        val artist: String = "",
        val artistMbid: String? = null,
    ) : Route

    /** A Library artist by id, or any artist by MBID. */
    @Serializable
    data class Artist(val libraryId: String? = null, val mbid: String? = null, val name: String = "") : Route

    /** One of the user's flows or saved playlists. */
    @Serializable
    data class Playlist(val id: String, val name: String, val isFlow: Boolean, val artworkUrl: String? = null) : Route

    /** A Browse playlist: Made for you, a mix, or an editorial Deezer playlist. */
    @Serializable
    data class BrowsePlaylist(val provider: String, val id: String, val name: String, val artworkUrl: String? = null) : Route

    @Serializable data class Genre(val name: String) : Route

    /** A page of Aurral's catalogue, or all of one of its rows. */
    @Serializable data class Explore(val category: String, val name: String, val section: String? = null) : Route

    /** One page of Settings: account, listening, playback, home or server. */
    @Serializable data class SettingsPage(val page: String) : Route
}

val Route.isTopLevel: Boolean
    get() = this is Route.Home || this is Route.Search || this is Route.Library ||
        this is Route.Discover || this is Route.Activity || this is Route.Settings

/** A back stack: the remote's Back button walks it, the side menu resets it. */
@Stable
class Navigator(initial: List<Route>) {
    val stack = mutableStateListOf<Route>().apply { addAll(initial.ifEmpty { listOf(Route.Home) }) }

    val current: Route get() = stack.last()

    /** The top-level section the current screen was reached from. */
    val section: Route get() = stack.firstOrNull { it.isTopLevel } ?: Route.Home

    fun push(route: Route) {
        if (stack.lastOrNull() == route) return
        if (route == Route.NowPlaying) stack.remove(Route.NowPlaying)
        stack.add(route)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** Opens a side-menu section from the top. */
    fun select(section: Route) {
        stack.clear()
        stack.add(section)
    }

    /** A stable key for one entry, for its saved screen state. */
    fun keyOf(index: Int): String = "$index:${stack[index]}"

    companion object {
        private val serializer = ListSerializer(Route.serializer())
        val saver: Saver<Navigator, String> = Saver(
            save = { AurralJson.encodeToString(serializer, it.stack.toList()) },
            restore = { Navigator(runCatching { AurralJson.decodeFromString(serializer, it) }.getOrDefault(emptyList())) },
        )
    }
}

@Composable
fun rememberNavigator(): Navigator = rememberSaveable(saver = Navigator.saver) { Navigator(listOf(Route.Home)) }
