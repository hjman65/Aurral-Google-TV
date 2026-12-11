package com.aurral.tv.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.CatalogSearch
import com.aurral.tv.core.LibrarySearch
import com.aurral.tv.core.Track
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.friendly
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.SectionTitle
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.components.TextInput
import com.aurral.tv.ui.components.TrackRow
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

private data class Results(val query: String, val library: LibrarySearch?, val catalog: CatalogSearch?, val error: String?)

@Composable
fun SearchScreen() {
    val api = LocalApi.current
    val nav = LocalNavigator.current
    val session = LocalSession.current
    val actions = rememberActions()
    var text by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<Results?>(null) }
    var searching by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }

    // Searches once typing pauses; the remote's keyboard is slow, so the pause is short.
    LaunchedEffect(text) {
        val q = text.trim()
        if (q.length < 2) {
            results = null
            searching = false
            return@LaunchedEffect
        }
        delay(400)
        searching = true
        results = coroutineScope {
            val library = async { runCatching { api.searchLibrary(q) } }
            val catalog = async { runCatching { api.searchCatalog(q) } }
            val lib = library.await()
            val cat = catalog.await()
            Results(q, lib.getOrNull(), cat.getOrNull(), lib.exceptionOrNull()?.friendly())
        }
        searching = false
    }
    LaunchedEffect(Unit) { if (text.isEmpty()) runCatching { field.requestFocus() } }

    val r = results
    val libraryTracks = r?.library?.tracks.orEmpty().map { it.toTrack() }
    val ownedArtists = r?.library?.artists.orEmpty()
    val ownedAlbums = r?.library?.albums.orEmpty()
    val playlists = r?.library?.playlists.orEmpty()
    val catalog = r?.catalog?.takeIf { it.status != "unavailable" }
    val ownedArtistNames = ownedArtists.map { it.name.lowercase() }.toSet()
    val newArtists = catalog?.artists.orEmpty().filter { !it.inLibrary && it.name.lowercase() !in ownedArtistNames }
    val newAlbums = catalog?.albums.orEmpty().filter { !it.inLibrary && it.id != null }
    val newTracks: List<Track> = catalog?.tracks.orEmpty().filter { !it.inLibrary }.map { it.toTrack() }
    val nothing = r != null && libraryTracks.isEmpty() && ownedArtists.isEmpty() && ownedAlbums.isEmpty() && playlists.isEmpty() &&
        newArtists.isEmpty() && newAlbums.isEmpty() && newTracks.isEmpty()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 28.dp, bottom = 48.dp)) {
        item("field") {
            TextInput(
                value = text,
                onValueChange = { text = it },
                placeholder = "Songs, albums, artists, playlists",
                imeAction = ImeAction.Search,
                focusRequester = field,
                leading = Icons.Search,
                modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
            )
        }
        when {
            r == null && searching -> item("loading") { Loading(Modifier.padding(32.dp), "Searching…") }
            r == null -> item("hint") {
                EmptyView(
                    "Search Aurral",
                    "Your Library first, then everything Aurral can find for you." +
                        if (session.user?.canRequest == true) " Long-press a song or open an album to add it." else "",
                    Modifier.padding(top = 48.dp),
                )
            }
            r.error != null && r.catalog == null -> item("error") { EmptyView("Search didn't work", r.error, Modifier.padding(top = 48.dp)) }
            nothing -> item("none") { EmptyView("Nothing found for “${r.query}”", modifier = Modifier.padding(top = 48.dp)) }
        }

        if (libraryTracks.isNotEmpty()) {
            item("songs-title") { SectionTitle("Songs in your Library", Modifier.padding(horizontal = ScreenPadding)) }
            itemsIndexed(libraryTracks.take(8), key = { _, t -> "s:${t.key}" }) { index, track ->
                Box(Modifier.padding(start = ScreenPadding - 14.dp, end = ScreenPadding)) {
                    TrackRow(
                        track,
                        onClick = { actions.play(libraryTracks, index) },
                        onLongClick = { actions.trackMenu(track, libraryTracks, index) },
                        showAlbum = true,
                        focusKey = "search:song:${track.key}",
                    )
                }
            }
        }
        if (ownedArtists.isNotEmpty() || newArtists.isNotEmpty()) {
            item("artists") {
                Shelf("Artists") {
                    items(ownedArtists, key = { "own:${it.id}:${it.libraryId}" }) { artist ->
                        MediaCard(
                            title = artist.name,
                            subtitle = "In your Library",
                            artwork = artist.image,
                            round = true,
                            onClick = {
                                nav.push(Route.Artist(libraryId = artist.libraryId.ifBlank { null }, mbid = artist.id.takeIf { artist.hasMbid }, name = artist.name))
                            },
                            focusKey = "search:artist:${artist.id}",
                        )
                    }
                    items(newArtists, key = { "cat:${it.id}" }) { artist ->
                        CatalogArtistCard(artist.id, artist.name, artist.image, artist.disambiguation, "search:catartist:${artist.id}")
                    }
                }
            }
        }
        if (ownedAlbums.isNotEmpty() || newAlbums.isNotEmpty()) {
            item("albums") {
                Shelf("Albums") {
                    items(ownedAlbums, key = { "own:${it.libraryId}" }) { album ->
                        MediaCard(
                            title = album.title,
                            subtitle = album.artistName,
                            artwork = album.coverUrl,
                            onClick = { nav.push(Route.Album(albumId = album.libraryId, title = album.title, artist = album.artistName)) },
                            onLongClick = {
                                actions.collectionMenu(album.title, load = { api -> api.albumTracks(album.libraryId).map { it.toTrack(albumId = album.libraryId) } })
                            },
                            focusKey = "search:album:${album.libraryId}",
                        )
                    }
                    items(newAlbums, key = { "cat:${it.id}" }) { album ->
                        val mbid = album.id!!
                        MediaCard(
                            title = album.title,
                            subtitle = listOfNotNull(album.artistName, album.releaseDate?.take(4)).joinToString(" · "),
                            artwork = album.coverUrl ?: releaseGroupCoverPath(mbid, album.artistName, album.title),
                            onClick = {
                                nav.push(Route.Album(releaseGroupMbid = mbid, title = album.title, artist = album.artistName, artistMbid = album.artistMbid))
                            },
                            focusKey = "search:catalbum:$mbid",
                        )
                    }
                }
            }
        }
        if (playlists.isNotEmpty()) {
            item("playlists") {
                Shelf("Playlists") {
                    items(playlists, key = { it.id }) { playlist ->
                        MediaCard(
                            title = playlist.name,
                            subtitle = playlist.trackCount?.let { songCount(it) },
                            artwork = "/api/playlists/artwork/${playlist.id}",
                            placeholder = Icons.Playlists,
                            onClick = { nav.push(Route.Playlist(playlist.id, playlist.name, isFlow = playlist.sourceFlowId != null)) },
                            focusKey = "search:playlist:${playlist.id}",
                        )
                    }
                }
            }
        }
        if (newTracks.isNotEmpty()) {
            item("catsongs-title") {
                SectionTitle("More songs", Modifier.padding(horizontal = ScreenPadding))
            }
            itemsIndexed(newTracks.take(8), key = { _, t -> "c:${t.key}" }) { _, track ->
                Box(Modifier.padding(start = ScreenPadding - 14.dp, end = ScreenPadding)) {
                    TrackRow(
                        track,
                        onClick = { actions.trackMenu(track) },
                        onLongClick = { actions.trackMenu(track) },
                        showAlbum = true,
                        focusKey = "search:catsong:${track.key}",
                        status = "Not in Library",
                    )
                }
            }
        }
        if (r != null && r.catalog?.status == "unavailable") {
            item("offline") {
                Text(
                    "Aurral's metadata service is unreachable, so only your Library was searched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AurralColors.Tertiary,
                    modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 16.dp),
                )
            }
        }
    }
}
