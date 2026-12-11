@file:OptIn(ExperimentalComposeUiApi::class)

package com.aurral.tv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Tab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibArtist
import com.aurral.tv.core.Track
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.PageResult
import com.aurral.tv.data.Paged
import com.aurral.tv.data.paged
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.components.TrackRow
import com.aurral.tv.ui.components.rememberFocus
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions

private data class Sort(val label: String, val sort: String, val direction: String = "asc")

private val albumSorts = listOf(
    Sort("Name", "name"),
    Sort("Recently added", "newest"),
    Sort("Release date", "released"),
    Sort("Recently played", "played"),
    Sort("Most played", "plays"),
)
private val artistSorts = listOf(Sort("Name", "name"), Sort("Recently added", "newest"), Sort("Recently played", "played"))
private val songSorts = listOf(Sort("Name", "name"), Sort("Recently added", "newest"), Sort("Recently played", "played"), Sort("Most played", "plays"))

private val tabs = listOf("Albums", "Artists", "Songs", "Genres", "Favorites")

@Composable
fun LibraryScreen() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var albumSort by rememberSaveable { mutableIntStateOf(0) }
    var artistSort by rememberSaveable { mutableIntStateOf(0) }
    var songSort by rememberSaveable { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
        Row(Modifier.padding(horizontal = ScreenPadding), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Library", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(end = 32.dp))
            TabRow(selectedTabIndex = tab, modifier = Modifier.focusRestorer()) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = tab == index,
                        onFocus = { tab = index },
                        modifier = Modifier.rememberFocus("tab:$index", primary = index == tab),
                    ) {
                        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // Albums and Artists have no Play row, so their sort button sits under
        // the tabs; Songs puts it under Play and Shuffle.
        when (tab) {
            0 -> SortButton(albumSorts, albumSort, "albums") { albumSort = it }
            1 -> SortButton(artistSorts, artistSort, "artists") { artistSort = it }
        }
        Box(Modifier.fillMaxSize()) {
            when (tab) {
                0 -> AlbumGrid(albumSorts[albumSort])
                1 -> ArtistGrid(artistSorts[artistSort])
                2 -> SongList(songSorts[songSort]) { SortButton(songSorts, songSort, "songs", Modifier.padding(top = 10.dp)) { songSort = it } }
                3 -> GenreGrid()
                else -> FavoritesView()
            }
        }
    }
}

/** A small "Sort: Name" button that picks the order from a menu. */
@Composable
private fun SortButton(sorts: List<Sort>, selected: Int, what: String, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val menu = LocalMenu.current
    Box(modifier.padding(horizontal = ScreenPadding)) {
        ActionButton(
            "Sort: ${sorts[selected].label}",
            Icons.Sort,
            onClick = {
                menu.show("Sort $what by", sorts.mapIndexed { index, sort ->
                    MenuItem(sort.label, if (index == selected) Icons.Check else null) { onSelect(index) }
                })
            },
            focusKey = "sort:$what",
            compact = true,
        )
    }
}

/** Loads the next page when the focus nears the end of what is loaded. */
@Composable
private fun <T> LoadMoreWhenNear(list: Paged<T>, lastVisible: () -> Int) {
    val app = LocalApp.current
    LaunchedEffect(list) {
        snapshotFlow { lastVisible() >= list.items.size - 18 }.collect { near ->
            if (near) list.loadMore(app.scope)
        }
    }
}

@Composable
private fun <T> PagedState(list: Paged<T>, empty: String, content: @Composable () -> Unit) {
    when {
        list.items.isEmpty() && list.error != null -> {
            val app = LocalApp.current
            ErrorView(list.error!!, onRetry = { list.retry(app.scope) })
        }
        list.items.isEmpty() && list.loading -> Loading()
        list.isEmptyAndDone -> EmptyView(empty)
        else -> content()
    }
}

@Composable
private fun AlbumGrid(sort: Sort, genre: String? = null) {
    val list = paged<LibAlbum>("library/albums/${sort.sort}/${genre.orEmpty()}", keyOf = { it.id }) { api, page ->
        val result = api.library("albums", page = page, pageSize = 60, sort = sort.sort, direction = sort.direction, genre = genre)
        PageResult(result.albums, result.hasMore, result.total)
    }
    val state = rememberLazyGridState()
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    PagedState(list, "No albums yet") {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(180.dp),
            state = state,
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            itemsIndexed(list.items, key = { _, album -> album.id }) { index, album ->
                AlbumCard(album, "album:${album.id}", primary = index == 0)
            }
        }
    }
}

@Composable
private fun ArtistGrid(sort: Sort) {
    val list = paged<LibArtist>("library/artists/${sort.sort}", keyOf = { it.id }) { api, page ->
        val result = api.library("artists", page = page, pageSize = 60, sort = sort.sort, direction = sort.direction)
        PageResult(result.artists, result.hasMore, result.total)
    }
    val state = rememberLazyGridState()
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    PagedState(list, "No artists yet") {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            state = state,
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            itemsIndexed(list.items, key = { _, artist -> artist.id }) { index, artist ->
                LibArtistCard(artist, "artist:${artist.id}", primary = index == 0)
            }
        }
    }
}

@Composable
private fun SongList(sort: Sort, sortButton: @Composable () -> Unit) {
    val actions = rememberActions()
    val list = paged<Track>("library/songs/${sort.sort}", keyOf = { it.key }) { api, page ->
        val result = api.library("tracks", page = page, pageSize = 100, sort = sort.sort, direction = sort.direction, availableOnly = true)
        val albums = result.albums.associateBy { it.id }
        PageResult(result.tracks.map { track -> track.toTrack(albums[track.albums.firstOrNull()?.albumId]) }, result.hasMore, result.total)
    }
    val state = rememberLazyListState()
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    PagedState(list, "No songs yet") {
        Column {
            Row(Modifier.padding(horizontal = ScreenPadding, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ActionButton("Play", Icons.Play, { actions.play(list.items.toList()) }, emphasized = true)
                ActionButton("Shuffle", Icons.Shuffle, { shuffleLibrary(actions) })
                list.total?.let {
                    Text("$it songs", color = AurralColors.Subtle, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 14.dp))
                }
            }
            sortButton()
            LazyColumn(
                state = state,
                contentPadding = PaddingValues(start = ScreenPadding - 14.dp, end = ScreenPadding, top = 8.dp, bottom = 48.dp),
            ) {
                itemsIndexed(list.items, key = { _, track -> track.key }) { index, track ->
                    TrackRow(
                        track,
                        onClick = { actions.play(list.items.toList(), index) },
                        onLongClick = { actions.trackMenu(track, list.items.toList(), index) },
                        showAlbum = true,
                        focusKey = "song:${track.key}",
                        primary = index == 0,
                    )
                }
            }
        }
    }
}

@Composable
private fun GenreGrid() {
    val nav = LocalNavigator.current
    val genres = query("library/genres", staleMs = 10 * 60_000) { api ->
        api.library("genres", pageSize = 100).genres.sortedByDescending { it.tracks }
    }
    val data = genres.data
    when {
        data == null && genres.error != null -> ErrorView(genres.error!!, genres::refresh)
        data == null -> Loading()
        data.isEmpty() -> EmptyView("No genres yet", "Genres come from your files' tags.")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(240.dp),
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            itemsIndexed(data, key = { _, genre -> genre.name }) { index, genre ->
                com.aurral.tv.ui.components.ActionCard(
                    title = genre.name,
                    subtitle = "${genre.albums} albums · ${genre.tracks} songs",
                    icon = Icons.Library,
                    onClick = { nav.push(Route.Genre(genre.name)) },
                    modifier = Modifier.width(240.dp),
                    focusKey = "genre:${genre.name}",
                    primary = index == 0,
                )
            }
        }
    }
}

@Composable
private fun FavoritesView() {
    val actions = rememberActions()
    val songs = query("favorites/songs", staleMs = 10_000) { api ->
        val result = api.library("tracks", pageSize = 100, favorite = true, sort = "favorited", availableOnly = false)
        val albums = result.albums.associateBy { it.id }
        result.tracks.map { it.toTrack(albums[it.albums.firstOrNull()?.albumId]) }
    }
    val albums = query("favorites/albums", staleMs = 10_000) { api -> api.library("albums", pageSize = 60, favorite = true, sort = "favorited").albums }
    val artists = query("favorites/artists", staleMs = 10_000) { api -> api.library("artists", pageSize = 60, favorite = true, sort = "favorited").artists }

    val tracks = songs.data.orEmpty()
    if (songs.data != null && albums.data != null && artists.data != null && tracks.isEmpty() && albums.data!!.isEmpty() && artists.data!!.isEmpty()) {
        EmptyView("No favorites yet", "Long-press a song, album or artist and choose Add to favorites.")
        return
    }
    if (songs.data == null && songs.loading) return Loading()
    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        albums.data?.takeIf { it.isNotEmpty() }?.let { list ->
            item("albums") { Shelf("Albums") { items(list, key = { it.id }) { AlbumCard(it, "fav:album:${it.id}") } } }
        }
        artists.data?.takeIf { it.isNotEmpty() }?.let { list ->
            item("artists") { Shelf("Artists") { items(list, key = { it.id }) { LibArtistCard(it, "fav:artist:${it.id}") } } }
        }
        if (tracks.isNotEmpty()) {
            item("songs-header") {
                Row(Modifier.padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Songs", style = MaterialTheme.typography.titleLarge)
                    ActionButton("Play", Icons.Play, { actions.play(tracks) }, emphasized = true, focusKey = "fav:play", primary = true)
                    ActionButton("Shuffle", Icons.Shuffle, { actions.play(tracks, shuffle = true) }, focusKey = "fav:shuffle")
                }
            }
            itemsIndexed(tracks, key = { _, t -> "fav:${t.key}" }) { index, track ->
                Box(Modifier.padding(start = ScreenPadding - 14.dp, end = ScreenPadding)) {
                    TrackRow(
                        track,
                        onClick = { actions.play(tracks, index) },
                        onLongClick = { actions.trackMenu(track, tracks, index) },
                        showAlbum = true,
                        focusKey = "fav:song:${track.key}",
                    )
                }
            }
        }
    }
}

@Composable
fun GenreScreen(route: Route.Genre) {
    Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(route.name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            val actions = rememberActions()
            ActionButton("Shuffle genre", Icons.Shuffle, {
                actions.playLoaded(shuffle = true) { api ->
                    val result = api.library("tracks", pageSize = 100, genre = route.name, availableOnly = true)
                    val albums = result.albums.associateBy { it.id }
                    result.tracks.map { it.toTrack(albums[it.albums.firstOrNull()?.albumId]) }
                }
            }, emphasized = true, focusKey = "genre:shuffle")
        }
        Spacer(Modifier.height(8.dp))
        AlbumGrid(Sort("Name", "name"), genre = route.name)
    }
}
