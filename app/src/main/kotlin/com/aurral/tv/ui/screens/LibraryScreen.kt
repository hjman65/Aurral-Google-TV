@file:OptIn(ExperimentalComposeUiApi::class)

package com.aurral.tv.ui.screens

import com.aurral.tv.core.toTracks
import com.aurral.tv.data.LibraryFilter
import com.aurral.tv.data.AppStore
import androidx.compose.runtime.remember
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Tab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import com.aurral.tv.core.Alphabet
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibArtist
import com.aurral.tv.core.Track
import com.aurral.tv.data.PageResult
import com.aurral.tv.data.Paged
import com.aurral.tv.data.paged
import com.aurral.tv.data.query
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.AlphabetStrip
import com.aurral.tv.ui.components.motionIn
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
import kotlinx.coroutines.launch

private data class Sort(val label: String, val sort: String, val direction: String = "asc")

// For date and play-count sorts the server puts the latest or most first
// when the direction is "asc".
private val sorts = listOf(
    Sort("Name A–Z", "name"),
    Sort("Name Z–A", "name", "desc"),
    Sort("Artist A–Z", "artist"),
    Sort("Artist Z–A", "artist", "desc"),
    Sort("Recently added", "newest"),
    Sort("Recently played", "played"),
    Sort("Most played", "plays"),
    Sort("Newest release", "released"),
)

// Artists can't be sorted by artist.
private val artistSorts = sorts.filter { it.sort != "artist" }

private data class Status(val label: String, val value: String?)

private val statuses = listOf(
    Status("Any status", null),
    Status("Monitored", "monitored"),
    Status("Not monitored", "unmonitored"),
    Status("Missing tracks", "missing"),
)

/** What a Library list shows: favorites only or all, a status, and an order. */
private data class ListFilter(val favorites: Boolean, val status: Status, val sort: Sort) {
    val key get() = "${if (favorites) "fav" else "all"}/${status.value.orEmpty()}/${sort.sort}/${sort.direction}"
    val isDefault get() = !favorites && status.value == null
}

private const val TAB_PLAYLISTS = "Playlists"

/** The filter and sort picked on one tab, kept while the app runs. */
private class FilterState(val noun: String, val sortChoices: List<Sort>, private val store: AppStore) {
    private val saved = store.libraryFilter(noun)
    var favorites by mutableStateOf(saved.favorites)
        private set
    var status by mutableIntStateOf(statuses.indexOfFirst { it.value == saved.status }.coerceAtLeast(0))
        private set
    var sort by mutableIntStateOf(
        sortChoices.indexOfFirst { it.sort == saved.sort && it.direction == saved.direction }.coerceAtLeast(0),
    )
        private set
    val filter get() = ListFilter(favorites, statuses[status], sortChoices[sort])

    fun update(favorites: Boolean = this.favorites, status: Int = this.status, sort: Int = this.sort) {
        this.favorites = favorites
        this.status = status
        this.sort = sort
        val chosen = sortChoices[sort]
        store.saveLibraryFilter(noun, LibraryFilter(favorites, statuses[status].value, chosen.sort, chosen.direction))
    }
}

@Composable
fun LibraryScreen() {
    // Playlists shows only to accounts allowed to open them.
    val canOpenPlaylists = LocalSession.current.user?.canOpenPlaylists != false
    val tabs = remember(canOpenPlaylists) {
        listOfNotNull("Albums", "Artists", "Songs", TAB_PLAYLISTS.takeIf { canOpenPlaylists }, "Genres", "Favorites")
    }
    var tabName by rememberSaveable { mutableStateOf(tabs.first()) }
    val tab = tabs.indexOf(tabName).coerceAtLeast(0)
    // Each tab's filter and order are kept between launches.
    val store = LocalApp.current.store
    val albums = remember { FilterState("albums", sorts, store) }
    val artists = remember { FilterState("artists", artistSorts, store) }
    val songs = remember { FilterState("songs", sorts, store) }
    // Down from a tab lands on its first filter, not whichever filter sits nearest below.
    val firstFilter = remember { FocusRequester() }
    val hasFilterBar = tabs[tab] == "Albums" || tabs[tab] == "Artists"

    Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
        Row(Modifier.padding(horizontal = ScreenPadding), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Library", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(end = 32.dp))
            TabRow(selectedTabIndex = tab, modifier = Modifier.focusRestorer()) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = tab == index,
                        onFocus = { tabName = label },
                        modifier = Modifier
                            .focusProperties { if (hasFilterBar) down = firstFilter }
                            .rememberFocus("tab:$label", primary = index == tab),
                    ) {
                        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // A tab's content slides in from the side the remote moved towards.
        var lastTab by remember { mutableIntStateOf(tab) }
        val direction = remember(tab) { if (tab < lastTab) -1 else 1 }
        SideEffect { lastTab = tab }
        Column(Modifier.fillMaxSize().motionIn(tab, offset = 40.dp * direction)) {
            // Albums and Artists have no Play row, so their filters sit under the
            // tabs; Songs puts them under Play and Shuffle.
            when (tabs[tab]) {
                "Albums" -> FilterBar(albums, first = firstFilter)
                "Artists" -> FilterBar(artists, first = firstFilter)
            }
            Box(Modifier.fillMaxSize()) {
                when (tabs[tab]) {
                    "Albums" -> AlbumGrid(albums.filter)
                    "Artists" -> ArtistGrid(artists.filter)
                    "Songs" -> SongList(songs.filter) { FilterBar(songs, Modifier.padding(top = 10.dp)) }
                    TAB_PLAYLISTS -> PlaylistGrid()
                    "Genres" -> GenreGrid()
                    else -> FavoritesView()
                }
            }
        }
    }
}

/** Three small buttons: all or favorites, a status, and the order. Each opens a menu. [first] is the first button, which the tabs move down to. */
@Composable
private fun FilterBar(state: FilterState, modifier: Modifier = Modifier, first: FocusRequester = remember { FocusRequester() }) {
    val menu = LocalMenu.current
    val all = "All ${state.noun}"
    Row(modifier.padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ActionButton(
            if (state.favorites) "Favorites" else all,
            if (state.favorites) Icons.Favorite else Icons.Library,
            modifier = Modifier.focusRequester(first),
            onClick = {
                menu.show("Show", listOf(
                    MenuItem(all, if (!state.favorites) Icons.Check else null) { state.update(favorites = false) },
                    MenuItem("Favorites", if (state.favorites) Icons.Check else null) { state.update(favorites = true) },
                ))
            },
            focusKey = "filter:${state.noun}:show",
            compact = true,
        )
        ActionButton(
            statuses[state.status].label,
            Icons.Filter,
            onClick = {
                menu.show("Status", statuses.mapIndexed { index, status ->
                    MenuItem(status.label, if (index == state.status) Icons.Check else null) { state.update(status = index) }
                })
            },
            focusKey = "filter:${state.noun}:status",
            compact = true,
        )
        ActionButton(
            state.sortChoices[state.sort].label,
            Icons.Sort,
            onClick = {
                menu.show("Sort ${state.noun} by", state.sortChoices.mapIndexed { index, sort ->
                    MenuItem(sort.label, if (index == state.sort) Icons.Check else null) { state.update(sort = index) }
                })
            },
            focusKey = "filter:${state.noun}:sort",
            compact = true,
        )
    }
}

/** A list beside its [AlphabetStrip], and what ties the two together. */
private class Letters(val show: Boolean, val here: MutableIntState, val target: MutableIntState, val focus: FocusRequester) {
    /** For each item: notes when it has focus, and lets a jump, or Left from the strip, give it focus. */
    fun item(index: Int): Modifier = if (!show) Modifier else Modifier
        .onFocusChanged { if (it.hasFocus) { here.intValue = index; target.intValue = index } }
        .then(if (index == target.intValue) Modifier.focusRequester(focus) else Modifier)
}

/**
 * [content] with the alphabet to its right, when the list is ordered by name
 * and long enough to need it. [nameOf] gives what an item is ordered by, and
 * [scrollTo] brings one on screen.
 */
@Composable
private fun <T> WithAlphabet(
    list: Paged<T>,
    sort: Sort,
    nameOf: (T) -> String,
    scrollTo: suspend (Int) -> Unit,
    content: @Composable (Letters) -> Unit,
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val here = remember(list) { mutableIntStateOf(0) }
    val target = remember(list) { mutableIntStateOf(0) }
    val focus = remember(list) { FocusRequester() }
    var finding by remember(list) { mutableStateOf(false) }
    val descending = sort.direction == "desc"
    val show = (sort.sort == "name" || sort.sort == "artist") && (list.total ?: list.items.size) > 24
    Box(Modifier.fillMaxSize()) {
        content(remember(list, show) { Letters(show, here, target, focus) })
        if (show) {
            AlphabetStrip(
                current = list.items.getOrNull(here.intValue)?.let { Alphabet.letterOf(nameOf(it)) } ?: Alphabet.OTHER,
                descending = descending,
                finding = finding,
                list = focus,
                onJump = { letter ->
                    scope.launch {
                        finding = true
                        val index = try {
                            list.loadUntil(app.scope) { items -> Alphabet.indexOf(items.map(nameOf), letter, descending) }
                        } finally {
                            finding = false
                        }
                        if (index == null) return@launch
                        scrollTo(index)
                        target.intValue = index
                        // The item takes focus once the list has placed it.
                        repeat(10) {
                            withFrameNanos {}
                            if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@launch
                        }
                    }
                },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, top = 12.dp, bottom = 27.dp),
            )
        }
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
private fun AlbumGrid(filter: ListFilter, genre: String? = null) {
    val list = paged<LibAlbum>("library/albums/${filter.key}/${genre.orEmpty()}", keyOf = { it.id }) { api, page ->
        val result = api.library(
            "albums", page = page, pageSize = 60, sort = filter.sort.sort, direction = filter.sort.direction,
            genre = genre, favorite = filter.favorites, status = filter.status.value,
        )
        PageResult(result.albums, result.hasMore, result.total)
    }
    val state = rememberLazyGridState()
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    PagedState(list, if (filter.isDefault) "No albums yet" else "No albums match") {
        WithAlphabet(
            list,
            filter.sort,
            nameOf = { if (filter.sort.sort == "artist") it.albumArtist.orEmpty() else it.title.orEmpty() },
            scrollTo = { state.scrollToItem(it) },
        ) { letters ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(170.dp),
                state = state,
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                itemsIndexed(list.items, key = { _, album -> album.id }) { index, album ->
                    AlbumCard(album, "album:${album.id}", letters.item(index), primary = index == 0, width = Dp.Unspecified)
                }
            }
        }
    }
}

@Composable
private fun ArtistGrid(filter: ListFilter) {
    val list = paged<LibArtist>("library/artists/${filter.key}", keyOf = { it.id }) { api, page ->
        val result = api.library(
            "artists", page = page, pageSize = 60, sort = filter.sort.sort, direction = filter.sort.direction,
            favorite = filter.favorites, status = filter.status.value,
        )
        PageResult(result.artists, result.hasMore, result.total)
    }
    val state = rememberLazyGridState()
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    PagedState(list, if (filter.isDefault) "No artists yet" else "No artists match") {
        WithAlphabet(list, filter.sort, nameOf = { it.name.orEmpty() }, scrollTo = { state.scrollToItem(it) }) { letters ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(170.dp),
                state = state,
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                itemsIndexed(list.items, key = { _, artist -> artist.id }) { index, artist ->
                    LibArtistCard(artist, "artist:${artist.id}", letters.item(index), primary = index == 0, width = Dp.Unspecified)
                }
            }
        }
    }
}

@Composable
private fun SongList(filter: ListFilter, filterBar: @Composable () -> Unit) {
    val actions = rememberActions()
    val list = paged<Track>("library/songs/${filter.key}", keyOf = { it.key }) { api, page ->
        val result = api.library(
            "tracks", page = page, pageSize = 100, sort = filter.sort.sort, direction = filter.sort.direction,
            favorite = filter.favorites, status = filter.status.value, availableOnly = true,
        )
        PageResult(result.toTracks(), result.hasMore, result.total)
    }
    val state = rememberLazyListState()
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    // The buttons stay when the list is empty, so a filter that matches
    // nothing can be changed back.
    Column {
        Row(Modifier.padding(horizontal = ScreenPadding, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val empty = list.items.isEmpty()
            ActionButton("Play", Icons.Play, { actions.play(list.items.toList()) }, emphasized = true, enabled = !empty, focusKey = "songs:play")
            ActionButton(
                "Shuffle",
                Icons.Shuffle,
                { shuffleLibrary(actions, filter.favorites, filter.status.value) },
                enabled = !empty,
                focusKey = "songs:shuffle",
            )
            list.total?.let {
                Text("$it songs", color = AurralColors.Subtle, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 14.dp))
            }
        }
        filterBar()
        PagedState(list, if (filter.isDefault) "No songs yet" else "No songs match") {
            WithAlphabet(
                list,
                filter.sort,
                nameOf = { if (filter.sort.sort == "artist") it.artist else it.title },
                scrollTo = { state.scrollToItem(it) },
            ) { letters ->
                LazyColumn(
                    state = state,
                    contentPadding = PaddingValues(start = ScreenPadding - 14.dp, end = ScreenPadding, top = 8.dp, bottom = 48.dp),
                ) {
                    itemsIndexed(list.items, key = { _, track -> track.key }) { index, track ->
                        TrackRow(
                            track,
                            onClick = { actions.play(list.items.toList(), index) },
                            onLongClick = { actions.trackMenu(track, list.items.toList(), index) },
                            modifier = letters.item(index),
                            showAlbum = true,
                            focusKey = "song:${track.key}",
                            primary = index == 0,
                        )
                    }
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
        result.toTracks()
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
                    result.toTracks()
                }
            }, emphasized = true, focusKey = "genre:shuffle")
        }
        Spacer(Modifier.height(8.dp))
        AlbumGrid(ListFilter(favorites = false, status = statuses[0], sort = sorts[0]), genre = route.name)
    }
}
