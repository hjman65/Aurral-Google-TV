package com.aurral.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.friendly
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.components.MenuHost
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.nav.Navigator
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.launch

val LocalMenu = staticCompositionLocalOf<MenuHost> { error("No menu host") }

/** What any screen can do with music: play it, queue it, star it, open where it came from. */
class Actions(
    private val app: AurralTvApp,
    private val api: AurralApi,
    private val session: Session,
    private val player: PlayerController,
    private val nav: Navigator,
    private val menu: MenuHost,
) {
    fun toast(text: String) = app.toaster.show(text)

    /** Runs [block] in the app's scope, so leaving the screen doesn't cancel it, and toasts a failure. */
    fun launch(failure: String, block: suspend () -> Unit) {
        app.scope.launch {
            try {
                block()
            } catch (e: Exception) {
                toast("$failure ${e.friendly()}")
            }
        }
    }

    fun play(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false) {
        if (tracks.none { it.isPlayable }) return toast("Nothing here can play yet.")
        player.play(tracks, start, shuffle)
    }

    /** Fetches a list, then plays it. */
    fun playLoaded(failure: String = "Couldn't play.", shuffle: Boolean = false, load: suspend (AurralApi) -> List<Track>) =
        launch(failure) {
            val tracks = load(api)
            if (tracks.none { it.isPlayable }) toast("Nothing here can play yet.") else player.play(tracks, shuffle = shuffle)
        }

    fun radio(label: String, trackIds: List<String> = emptyList(), albumIds: List<String> = emptyList(), artists: List<RadioArtist> = emptyList()) =
        launch("Couldn't start radio.") {
            val tracks = api.radio(trackIds, albumIds, artists, limit = 50).map { it.toTrack() }
            if (tracks.isEmpty()) toast("There isn't enough in your Library for $label radio yet.")
            else {
                player.play(tracks)
                toast("$label radio")
            }
        }

    fun toggleFavorite(id: String?, name: String) {
        if (id == null) return
        launch("Couldn't change favorites.") {
            val starred = app.favorites.toggle(api, id)
            toast(if (starred) "Added $name to favorites" else "Removed $name from favorites")
        }
    }

    fun openAlbum(track: Track) {
        when {
            track.libraryAlbumId != null -> nav.push(Route.Album(albumId = track.libraryAlbumId, title = track.album.orEmpty(), artist = track.artist))
            track.albumMbid != null -> nav.push(Route.Album(releaseGroupMbid = track.albumMbid, title = track.album.orEmpty(), artist = track.artist, artistMbid = track.artistMbid))
            else -> toast("Aurral doesn't know this song's album.")
        }
    }

    fun openArtist(track: Track) {
        if (track.libraryArtistId == null && track.artistMbid == null) return toast("Aurral doesn't know this artist yet.")
        nav.push(Route.Artist(libraryId = track.libraryArtistId, mbid = track.artistMbid, name = track.artist))
    }

    fun requestTrack(track: Track) = launch("Couldn't request it.") {
        val result = api.requestTrack(track)
        toast(
            when {
                result.alreadyOwned -> "${track.title} is already in your Library."
                else -> "Requested ${track.title}. Aurral will download it."
            },
        )
    }

    /** The long-press menu for a song. [list] and [index] let "Play from here" keep the rest. */
    fun trackMenu(track: Track, list: List<Track> = emptyList(), index: Int = -1) {
        val items = buildList {
            if (track.isPlayable) {
                add(MenuItem("Play next", Icons.PlayNext) { player.playNext(listOf(track)); toast("Plays next: ${track.title}") })
                add(MenuItem("Add to queue", Icons.Queue) { player.enqueue(listOf(track)); toast("Added to queue: ${track.title}") })
            }
            track.libraryTrackId?.let { id ->
                add(MenuItem("Start radio", Icons.Radio) { radio(track.title, trackIds = listOf(id)) })
            }
            if (track.favoriteId != null) {
                val starred = track.favoriteId in app.favorites
                add(MenuItem(if (starred) "Remove from favorites" else "Add to favorites", if (starred) Icons.Favorite else Icons.FavoriteBorder) {
                    toggleFavorite(track.favoriteId, track.title)
                })
            }
            if (track.streamPath == null && session.user?.canRequest == true && track.libraryTrackId == null) {
                add(MenuItem("Add to Library", Icons.Download) { requestTrack(track) })
            }
            if (track.libraryAlbumId != null || track.albumMbid != null) add(MenuItem("Go to album", Icons.Album) { openAlbum(track) })
            if (track.libraryArtistId != null || track.artistMbid != null) add(MenuItem("Go to artist", Icons.Person) { openArtist(track) })
            if (index >= 0 && list.size > 1) add(MenuItem("Play from here", Icons.Play) { play(list, index) })
        }
        menu.show("${track.title} · ${track.artist}", items)
    }

    /** The long-press menu for a whole collection, given how to load its songs. */
    fun collectionMenu(title: String, load: suspend (AurralApi) -> List<Track>, extra: List<MenuItem> = emptyList()) {
        menu.show(
            title,
            listOf(
                MenuItem("Play", Icons.Play) { playLoaded(load = load) },
                MenuItem("Shuffle", Icons.Shuffle) { playLoaded(shuffle = true, load = load) },
                MenuItem("Play next", Icons.PlayNext) { launch("Couldn't queue it.") { player.playNext(load(api)); toast("Plays next: $title") } },
                MenuItem("Add to queue", Icons.Queue) { launch("Couldn't queue it.") { player.enqueue(load(api)); toast("Added to queue: $title") } },
            ) + extra,
        )
    }
}

@Composable
fun rememberActions(): Actions {
    val app = LocalApp.current
    val api = LocalApi.current
    val session = LocalSession.current
    val player = LocalPlayer.current
    val nav = LocalNavigator.current
    val menu = LocalMenu.current
    return remember(app, api, session, player, nav, menu) { Actions(app, api, session, player, nav, menu) }
}
