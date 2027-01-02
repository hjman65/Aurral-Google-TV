package com.aurral.tv.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.CatalogAlbum
import com.aurral.tv.core.CatalogArtist
import com.aurral.tv.core.CatalogSearch
import com.aurral.tv.core.CatalogTrack
import com.aurral.tv.core.LibrarySearch
import com.aurral.tv.core.LibrarySearchAlbum
import com.aurral.tv.core.LibrarySearchArtist
import com.aurral.tv.core.LibrarySearchPlaylist
import com.aurral.tv.core.Track
import com.aurral.tv.core.VoiceRequest
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.songsFor
import com.aurral.tv.core.toTrack
import com.aurral.tv.core.withPreview
import com.aurral.tv.data.friendly
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.components.UnderHeading
import com.aurral.tv.ui.components.TextInput
import com.aurral.tv.ui.components.TrackRow
import com.aurral.tv.ui.components.rememberVoiceInput
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long after the other results the wider search is asked for, which MusicBrainz limits to one a second. */
private const val WIDEN_AFTER_MS = 700L

private const val CHECK_PREVIEWS_AFTER_MS = 1_500L

/** What a search found, sorted into what the screen shows. */
private data class Results(
    val query: String,
    val libraryTracks: List<Track>,
    val ownedArtists: List<LibrarySearchArtist>,
    val ownedAlbums: List<LibrarySearchAlbum>,
    val playlists: List<LibrarySearchPlaylist>,
    val newArtists: List<CatalogArtist>,
    val newAlbums: List<CatalogAlbum>,
    val newTracks: List<Track>,
    /** False while only the Library has answered. */
    val complete: Boolean,
    val catalogFailed: Boolean,
    val catalogUnavailable: Boolean,
    val error: String?,
) {
    val isEmpty: Boolean
        get() = libraryTracks.isEmpty() && ownedArtists.isEmpty() && ownedAlbums.isEmpty() && playlists.isEmpty() &&
            newArtists.isEmpty() && newAlbums.isEmpty() && newTracks.isEmpty()
}

/** Sorts the answers off the main thread, once, so drawing the screen only reads them. */
private suspend fun resultsOf(
    query: String,
    library: LibrarySearch?,
    catalog: CatalogSearch?,
    complete: Boolean,
    error: String? = null,
    wider: List<CatalogTrack> = emptyList(),
): Results =
    withContext(Dispatchers.Default) {
        val found = catalog?.takeIf { it.status != "unavailable" }
        val ownedArtists = library?.artists.orEmpty()
        val ownedNames = ownedArtists.mapTo(HashSet()) { it.name.lowercase() }
        Results(
            query = query,
            libraryTracks = library?.tracks.orEmpty().map { it.toTrack() },
            ownedArtists = ownedArtists,
            ownedAlbums = library?.albums.orEmpty(),
            playlists = library?.playlists.orEmpty(),
            newArtists = found?.artists.orEmpty().filter { !it.inLibrary && it.name.lowercase() !in ownedNames },
            newAlbums = found?.albums.orEmpty().filter { !it.inLibrary && it.id != null },
            newTracks = songsFor(query, found?.tracks.orEmpty(), wider).map { it.toTrack().withPreview() },
            complete = complete,
            catalogFailed = catalog == null,
            catalogUnavailable = catalog?.status == "unavailable",
            error = error,
        )
    }

@Composable
fun SearchScreen() {
    val app = LocalApp.current
    val api = LocalApi.current
    val nav = LocalNavigator.current
    val session = LocalSession.current
    val actions = rememberActions()
    // Read only by the field, so typing doesn't redraw the results.
    val text = rememberSaveable { mutableStateOf("") }
    fun cacheKey(query: String) = "${api.serverUrl}|search|$query"
    // Coming back from an album shows the results at once while they refresh.
    var results by remember { mutableStateOf(app.cache.get<Results>(cacheKey(text.value.trim()))?.first) }
    var searching by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val mic = remember { FocusRequester() }

    val deletions by app.libraryDeletions.collectAsState()

    // The Library is searched on every character. The wider catalog, which asks
    // a service on the internet, waits for a moment's pause.
    LaunchedEffect(api) {
        val scope = this
        var typed = 0
        var shown = 0 // Which character's results are on screen, so a slow older answer can't replace a newer one.
        var lastCatalog: CatalogSearch? = null
        val running = ArrayDeque<Job>()
        // Searched again once something was deleted, which may be among the results.
        snapshotFlow { text.value.trim() to deletions }.collectLatest { (q, _) ->
            val turn = ++typed
            if (q.isEmpty()) {
                shown = turn
                lastCatalog = null
                results = null
                searching = false
                return@collectLatest
            }
            app.cache.get<Results>(cacheKey(q))?.let {
                shown = turn
                results = it.first
            }
            searching = true
            // Started outside this block, which the next character cancels: typing
            // faster than the server answers still shows results along the way.
            val library = scope.async { runCatching { api.searchLibrary(q) } }
            running.addLast(library)
            while (running.size > 3) running.removeFirst().cancel()
            scope.launch {
                val lib = library.await().getOrNull() ?: return@launch
                // The last catalog results stay until the new ones come, so the page doesn't jump at each character.
                val partial = resultsOf(q, lib, lastCatalog.takeIf { q.length > 1 }, complete = false)
                if (turn > shown) {
                    shown = turn
                    results = partial
                }
            }
            if (q.length > 1) {
                delay(300)
                val catalog = runCatching { api.searchCatalog(q) }.getOrNull()
                val lib = library.await()
                val error = lib.exceptionOrNull()?.friendly()
                val widens = session.hasFeature("musicbrainzSearchFallback") && q.length > 2
                if (widens) {
                    // Results from before have the wider search's songs, which would go and come back.
                    if (shown != turn || results?.complete != true) {
                        lastCatalog = catalog
                        shown = turn
                        results = resultsOf(q, lib.getOrNull(), catalog, complete = false, error = error)
                    }
                    delay(WIDEN_AFTER_MS)
                }
                val wider = if (widens) runCatching { api.searchWiderSongs(q) }.getOrNull().orEmpty() else emptyList()
                val all = resultsOf(q, lib.getOrNull(), catalog, complete = true, error = error, wider = wider)
                if (all.error == null && !all.catalogFailed) app.cache.put(cacheKey(q), all)
                lastCatalog = catalog
                shown = turn
                results = all
            } else {
                library.await()
            }
            searching = false
        }
    }
    // "Play …" plays it; anything else is searched for.
    val speak = rememberVoiceInput { said ->
        val request = VoiceRequest.parse(said)
        if (request != null) app.voiceRequest.value = request else text.value = said
    }
    LaunchedEffect(Unit) {
        if (text.value.isEmpty()) runCatching { (if (speak != null) mic else field).requestFocus() }
    }
    // A spoken request that matched nothing is searched for instead.
    LaunchedEffect(Unit) {
        app.searchFor.filterNotNull().collect {
            text.value = it
            app.searchFor.value = null
        }
    }

    val r = results
    // Nothing to show so far, but the search isn't over.
    val waiting = r == null || (!r.complete && r.isEmpty)
    val libraryTracks = r?.libraryTracks.orEmpty()
    val ownedArtists = r?.ownedArtists.orEmpty()
    val ownedAlbums = r?.ownedAlbums.orEmpty()
    val playlists = r?.playlists.orEmpty()
    val newArtists = r?.newArtists.orEmpty()
    val newAlbums = r?.newAlbums.orEmpty()
    val newTracks = r?.newTracks.orEmpty().let { found ->
        // They can play at once; songs Aurral finds no preview for stop offering one when checked.
        // That waits until the typing is over, as Apple soon refuses a server that asks a lot.
        val without = if (r?.complete != true || found.isEmpty()) null
        else query("search/previews/${found.joinToString(",") { it.key }}", staleMs = 10 * 60_000) { api ->
            delay(CHECK_PREVIEWS_AFTER_MS)
            api.withoutMissingPreviews(found, session.hasFeature("fullPreviews")).filter { !it.isPlayable }.map { it.key }
        }
        found.map { if (it.key in without?.data.orEmpty()) it.copy(previewUrl = null) else it }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 28.dp, bottom = 48.dp)) {
        item("field") {
            Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
                if (speak != null) {
                    ActionButton(null, Icons.Mic, speak::press, Modifier.focusRequester(mic), emphasized = true, focusKey = "search:mic")
                    Spacer(Modifier.width(16.dp))
                }
                TextInput(
                    value = if (speak?.listening == true) speak.heard else text.value,
                    onValueChange = { text.value = it },
                    placeholder = if (speak?.listening == true) "Listening… say a song, album or artist, or “play” and its name" else "Songs, albums, artists, playlists",
                    imeAction = ImeAction.Search,
                    focusRequester = field,
                    leading = Icons.Search,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        when {
            waiting && searching -> item("loading") { Loading(Modifier.padding(32.dp), "Searching…") }
            waiting -> item("hint") {
                EmptyView(
                    "Search Aurral",
                    "Your Library first, then everything Aurral can find for you." +
                        if (session.user?.canRequest == true) " Long-press a song or open an album to add it." else "",
                    Modifier.padding(top = 48.dp),
                )
            }
            r.error != null && r.catalogFailed -> item("error") { EmptyView("Search didn't work", r.error, Modifier.padding(top = 48.dp)) }
            r.complete && r.isEmpty -> item("none") { EmptyView("Nothing found for “${r.query}”", modifier = Modifier.padding(top = 48.dp)) }
        }

        if (libraryTracks.isNotEmpty()) {
            itemsIndexed(libraryTracks.take(8), key = { _, t -> "s:${t.key}" }, contentType = { i, _ -> if (i == 0) "song-first" else "song" }) { index, track ->
                UnderHeading(if (index == 0) "Songs in your Library" else null) { Box(Modifier.padding(start = ScreenPadding - 14.dp, end = ScreenPadding)) {
                    TrackRow(
                        track,
                        onClick = { actions.play(libraryTracks, index) },
                        onLongClick = { actions.trackMenu(track, libraryTracks, index) },
                        showAlbum = true,
                        focusKey = "search:song:${track.key}",
                    )
                } }
            }
        }
        if (ownedArtists.isNotEmpty() || newArtists.isNotEmpty()) {
            item("artists", contentType = "shelf") {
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
            item("albums", contentType = "shelf") {
                Shelf("Albums") {
                    items(ownedAlbums, key = { "own:${it.libraryId}" }) { album ->
                        MediaCard(
                            title = album.title,
                            subtitle = album.artistName,
                            artwork = album.coverUrl,
                            onClick = { nav.push(Route.Album(albumId = album.libraryId, title = album.title, artist = album.artistName)) },
                            onLongClick = {
                                actions.collectionMenu(
                                    album.title,
                                    load = { api -> api.albumTracks(album.libraryId).map { it.toTrack(albumId = album.libraryId) } },
                                    extra = listOfNotNull(actions.deleteAlbumItem(album.libraryId, album.title, album.artistName)),
                                )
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
            item("playlists", contentType = "shelf") {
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
            itemsIndexed(newTracks, key = { _, t -> "c:${t.key}" }, contentType = { i, _ -> if (i == 0) "song-first" else "song" }) { index, track ->
                UnderHeading(if (index == 0) "Songs not in your Library" else null) { Box(Modifier.padding(start = ScreenPadding - 14.dp, end = ScreenPadding)) {
                    TrackRow(
                        track,
                        onClick = { if (track.isPlayable) actions.play(newTracks, index) else actions.trackMenu(track) },
                        onLongClick = { actions.trackMenu(track, newTracks, index) },
                        showAlbum = true,
                        focusKey = "search:catsong:${track.key}",
                        status = if (track.isPlayable) null else "No preview",
                    )
                } }
            }
        }
        if (r?.catalogUnavailable == true) {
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
