@file:OptIn(ExperimentalComposeUiApi::class)

package com.aurral.tv.ui.screens

import com.aurral.tv.ui.components.tabColors
import com.aurral.tv.ui.components.TitleTop
import com.aurral.tv.ui.components.ScreenTitle
import com.aurral.tv.core.LibrarySource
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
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
import com.aurral.tv.ui.components.LocalMenuEntryFocus
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.AlphabetStrip
import com.aurral.tv.ui.components.motionIn
import com.aurral.tv.ui.components.fadeTopEdge
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.ScreenPadding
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
    val source get() = LibrarySource(favorite = favorites, status = status.value)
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
        listOfNotNull("Albums", "Artists", "Songs", TAB_PLAYLISTS.takeIf { canOpenPlaylists }, "Genres")
    }
    var tabName by rememberSaveable { mutableStateOf(tabs.first()) }
    val tab = tabs.indexOf(tabName).coerceAtLeast(0)
    // Each tab's filter and order are kept between launches.
    val store = LocalApp.current.store
    val albums = remember { FilterState("albums", sorts, store) }
    val artists = remember { FilterState("artists", artistSorts, store) }
    val songs = remember { FilterState("songs", sorts, store) }
    // Down from a tab lands on the first button under it, not whichever sits nearest.
    val firstFilter = remember { FocusRequester() }
    val menuEntry = LocalMenuEntryFocus.current
    val hasButtons = tabs[tab] in listOf("Albums", "Artists", "Songs")

    // The title and tabs are kept close together and near the top, to leave the room to the list,
    // and fold away with the filters once the list scrolls.
    val chrome = remember { LibraryChrome() }
    androidx.compose.runtime.CompositionLocalProvider(LocalLibraryChrome provides chrome) {
    Column(Modifier.fillMaxSize().padding(top = TitleTop)) {
        Column(
            Modifier.libraryChrome("header").fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ScreenTitle("Library")
            TabRow(selectedTabIndex = tab, modifier = Modifier.focusRestorer()) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = tab == index,
                        onFocus = { tabName = label },
                        colors = tabColors(),
                        modifier = Modifier
                            .focusProperties {
                                if (hasButtons) down = firstFilter
                                if (index == 0 && menuEntry != null) left = menuEntry
                            }
                            .rememberFocus("tab:$label", primary = index == tab),
                    ) {
                        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
        }
        // A tab's content slides in from the side the remote moved towards.
        var lastTab by remember { mutableIntStateOf(tab) }
        val direction = remember(tab) { if (tab < lastTab) -1 else 1 }
        SideEffect { lastTab = tab }
        Column(Modifier.fillMaxSize().motionIn(tab, offset = 40.dp * direction)) {
            // Songs draws its own, with Play and Shuffle on the same line.
            when (tabs[tab]) {
                "Albums" -> FilterBar(albums, first = firstFilter)
                "Artists" -> FilterBar(artists, first = firstFilter)
            }
            // Covers fade out at the top edge rather than stop at a hard line.
            Box(Modifier.fillMaxSize().fadeTopEdge({ chrome.scrolled }, 28.dp)) {
                when (tabs[tab]) {
                    "Albums" -> AlbumGrid(albums.filter)
                    "Artists" -> ArtistGrid(artists.filter)
                    "Songs" -> SongList(songs, firstFilter)
                    TAB_PLAYLISTS -> PlaylistGrid()
                    else -> GenreGrid()
                }
            }
        }
    }
    }
}

/** Three small buttons: all or favorites, a status, and the order. Each opens a menu. [first] is the first button, which the tabs move down to. [before] goes ahead of them on the same line; when its first button can take focus, [startsRow] is false and that button has [first] instead. */
@Composable
private fun FilterBar(
    state: FilterState,
    first: FocusRequester,
    startsRow: Boolean = true,
    before: @Composable () -> Unit = {},
) {
    val menuEntry = LocalMenuEntryFocus.current
    val menu = LocalMenu.current
    val all = "All ${state.noun}"
    Row(
        Modifier.libraryChrome("filters:${state.noun}").fillMaxWidth().padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        before()
        ActionButton(
            if (state.favorites) "Favorites" else all,
            if (state.favorites) Icons.Favorite else Icons.Library,
            modifier = if (startsRow) Modifier.focusRequester(first).focusProperties { if (menuEntry != null) left = menuEntry } else Modifier,
            onClick = {
                menu.show("Show", listOf(
                    MenuItem(all, if (!state.favorites) Icons.Check else null) { state.update(favorites = false) },
                    MenuItem("Favorites", if (state.favorites) Icons.Check else null) { state.update(favorites = true) },
                ))
            },
            focusKey = "filter:${state.noun}:show",
            small = true,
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
            small = true,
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
            small = true,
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
        // Asked again once a read under way is done, as after a change in the Library: it lets this one pass by.
        snapshotFlow { !list.loading && lastVisible() >= list.items.size - 18 }.collect { near ->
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
    ReportScrolled(state)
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
                    // In the Library the tabs above take first focus; a genre page starts on its first album.
                    AlbumCard(album, "album:${album.id}", letters.item(index), primary = genre != null && index == 0, width = Dp.Unspecified)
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
    ReportScrolled(state)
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
private fun SongList(songs: FilterState, first: FocusRequester) {
    val filter = songs.filter
    val actions = rememberActions()
    val menuEntry = LocalMenuEntryFocus.current
    val list = paged<Track>("library/songs/${filter.key}", keyOf = { it.key }) { api, page ->
        val result = api.library(
            "tracks", page = page, pageSize = 100, sort = filter.sort.sort, direction = filter.sort.direction,
            favorite = filter.favorites, status = filter.status.value,
            // Every favorite shows, even one whose file is missing.
            availableOnly = !filter.favorites,
        )
        PageResult(result.toTracks(), result.hasMore, result.total)
    }
    val state = rememberLazyListState()
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    ReportScrolled(state)
    Column {
        // One line for everything, to leave the room to the songs. With nothing to play the
        // buttons only dim, so the line keeps still while a new filter loads.
        val empty = list.items.isEmpty()
        FilterBar(songs, first = first, startsRow = empty) {
            ActionButton(
                "Play",
                Icons.Play,
                { actions.play(list.items.toList(), source = filter.source) },
                if (empty) Modifier else Modifier.focusRequester(first).focusProperties { if (menuEntry != null) left = menuEntry },
                emphasized = true,
                enabled = !empty,
                focusKey = "songs:play",
                small = true,
            )
            ActionButton(
                "Shuffle",
                Icons.Shuffle,
                { shuffleLibrary(actions, filter.source) },
                Modifier.padding(end = 12.dp),
                enabled = !empty,
                focusKey = "songs:shuffle",
                small = true,
            )
        }
        PagedState(list, if (filter.isDefault) "No songs yet" else "No songs match") {
            WithAlphabet(
                list,
                filter.sort,
                nameOf = { if (filter.sort.sort == "artist") it.artist else it.title },
                // One past the count, which comes first in the list.
                scrollTo = { state.scrollToItem(it + 1) },
            ) { letters ->
                LazyColumn(
                    state = state,
                    contentPadding = PaddingValues(start = ScreenPadding - 14.dp, end = ScreenPadding, top = 6.dp, bottom = 48.dp),
                ) {
                    // In the list, so it scrolls away with the songs.
                    item("count") {
                        Text(
                            list.total?.let(::songCount).orEmpty(),
                            color = AurralColors.Subtle,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 14.dp, bottom = 4.dp),
                        )
                    }
                    itemsIndexed(list.items, key = { _, track -> track.key }) { index, track ->
                        TrackRow(
                            track,
                            onClick = { actions.play(list.items.toList(), index, source = filter.source) },
                            onLongClick = { actions.trackMenu(track, list.items.toList(), index, source = filter.source) },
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
    val state = rememberLazyGridState()
    ReportScrolled(state)
    when {
        data == null && genres.error != null -> ErrorView(genres.error!!, genres::refresh)
        data == null -> Loading()
        data.isEmpty() -> EmptyView("No genres yet", "Genres come from your files' tags.")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(240.dp),
            state = state,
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
fun GenreScreen(route: Route.Genre) {
    val actions = rememberActions()
    val menuEntry = LocalMenuEntryFocus.current
    Column(Modifier.fillMaxSize().padding(top = TitleTop)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenTitle(route.name, Modifier.padding(bottom = 4.dp))
            ActionButton("Shuffle genre", Icons.Shuffle, {
                shuffleLibrary(actions, LibrarySource(genre = route.name))
            }, Modifier.focusProperties { if (menuEntry != null) left = menuEntry }, emphasized = true, focusKey = "genre:shuffle", compact = true)
        }
        Spacer(Modifier.height(4.dp))
        AlbumGrid(ListFilter(favorites = false, status = statuses[0], sort = sorts[0]), genre = route.name)
    }
}

/**
 * The Library's title, tabs and filters, which fold away once the list under
 * them scrolls, to leave the screen to the covers, and come back at the top of
 * the list or when focus goes up to them.
 */
@androidx.compose.runtime.Stable
internal class LibraryChrome {
    var scrolled by mutableStateOf(false)
        private set
    private var makesRoom by mutableStateOf(false)
    internal val focused = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    val hidden get() = makesRoom && focused.values.none { it }

    /** The unfolded height of each part, in pixels. */
    internal val heights = HashMap<String, Int>()

    /**
     * Takes in where the list is: whether it is [scrolled] away from its top,
     * and by how much its content is taller than the space it has, [overflow].
     * A list with less left over than folding gives back would then fit, stand
     * at its top and unfold everything again, over and over; it doesn't fold.
     */
    fun update(scrolled: Boolean, overflow: Int, margin: Int) {
        this.scrolled = scrolled
        makesRoom = scrolled && (makesRoom || overflow > heights.values.sum() + margin)
    }
}

internal val LocalLibraryChrome = androidx.compose.runtime.staticCompositionLocalOf<LibraryChrome?> { null }

/** A piece of the Library's top area, named [part], folding away with the others. */
@Composable
private fun Modifier.libraryChrome(part: String): Modifier {
    val chrome = LocalLibraryChrome.current ?: return this
    val shown by androidx.compose.animation.core.animateFloatAsState(
        if (chrome.hidden) 0f else 1f,
        androidx.compose.animation.core.tween(com.aurral.tv.ui.components.MotionMs),
        label = "library chrome",
    )
    androidx.compose.runtime.DisposableEffect(part) { onDispose { chrome.focused.remove(part); chrome.heights.remove(part) } }
    return this
        .onFocusChanged { chrome.focused[part] = it.hasFocus }
        .clipToBounds()
        .fold({ chrome.heights[part] = it }) { shown }
}

/** Shrinks to [shown] of its height, sliding up out of the space it gives back. */
private fun Modifier.fold(onHeight: (Int) -> Unit, shown: () -> Float) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    onHeight(placeable.height)
    val fraction = shown()
    val height = (placeable.height * fraction).toInt()
    layout(placeable.width, height) {
        placeable.placeWithLayer(0, height - placeable.height) { alpha = fraction }
    }
}

/** Tells the Library's top area whether this tab's list is scrolled away from its top, and how much taller it is than its space. */
@Composable
private fun ReportScrolled(scrolled: () -> Boolean, overflow: () -> Int) {
    val chrome = LocalLibraryChrome.current ?: return
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.roundToPx() }
    LaunchedEffect(chrome) { snapshotFlow { scrolled() to overflow() }.collect { (away, over) -> chrome.update(away, over, margin) } }
    androidx.compose.runtime.DisposableEffect(chrome) { onDispose { chrome.update(scrolled = false, overflow = 0, margin = margin) } }
}

@Composable
internal fun ReportScrolled(state: androidx.compose.foundation.lazy.grid.LazyGridState) = ReportScrolled({ state.canScrollBackward }) {
    val info = state.layoutInfo
    val row = info.visibleItemsInfo.maxOfOrNull { it.size.height } ?: return@ReportScrolled 0
    val rows = (info.totalItemsCount + info.maxSpan - 1) / info.maxSpan
    rows * (row + info.mainAxisItemSpacing) - info.mainAxisItemSpacing + info.beforeContentPadding + info.afterContentPadding - info.viewportSize.height
}

@Composable
private fun ReportScrolled(state: androidx.compose.foundation.lazy.LazyListState) = ReportScrolled({ state.canScrollBackward }) {
    val info = state.layoutInfo
    if (info.visibleItemsInfo.isEmpty()) return@ReportScrolled 0
    val row = info.visibleItemsInfo.sumOf { it.size } / info.visibleItemsInfo.size
    info.totalItemsCount * (row + info.mainAxisItemSpacing) + info.beforeContentPadding + info.afterContentPadding - info.viewportSize.height
}
