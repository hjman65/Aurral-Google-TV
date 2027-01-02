package com.aurral.tv.ui.screens

import com.aurral.tv.ui.components.TitleTop
import com.aurral.tv.ui.components.ScreenTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.PlaylistJob
import com.aurral.tv.core.byAdded
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.LibraryFilter
import com.aurral.tv.data.Query
import com.aurral.tv.data.friendly
import com.aurral.tv.data.query
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.rememberFocusGiver
import com.aurral.tv.ui.components.rememberGridKeys
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.StillWhenVisibleScrolling
import com.aurral.tv.ui.components.SectionAtTopScrolling
import com.aurral.tv.ui.components.wholeSection
import com.aurral.tv.ui.components.coverAboveSection
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Ways to find new music: what to browse by, then rows of playlists. Flows and Made for you live on Home. */
@Composable
fun DiscoverScreen() {
    val aurrals = LocalSession.current.hasFeature("nativePlaylists")
    val explore = query(if (aurrals) "browse/explore" else "browse/none", staleMs = 10 * 60_000) { if (aurrals) it.explorePage() else null }
    // Home loads the same shelf.
    val shelf = query(if (aurrals) "browse/none" else "browse/shelf", staleMs = 10 * 60_000) { if (aurrals) null else it.browseShelf() }
    val ways = explore.data?.ways().orEmpty()
    val categories = (if (aurrals) explore.data?.sections else shelf.data?.categories)?.filter { it.playlists.isNotEmpty() }
    if (categories == null) {
        val browse = if (aurrals) explore else shelf
        val error = browse.error
        return if (error != null && !browse.loading) ErrorView(error, browse::refresh) else Loading()
    }

    // The page title rides with the first shelf, so it stays on screen there.
    val title: @Composable () -> Unit = { ScreenTitle("Discover", Modifier.padding(bottom = 6.dp)) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    SectionAtTopScrolling { LazyColumn(Modifier.fillMaxSize().coverAboveSection(listState), state = listState, contentPadding = PaddingValues(top = TitleTop, bottom = 240.dp)) {
        if (ways.isNotEmpty()) {
            item("ways") {
                Shelf("Browse by", Modifier.wholeSection(), above = title) {
                    items(ways, key = { it.id }) { TopicCard(it, "pl:way:${it.id}", primary = it == ways.first()) }
                }
            }
        } else if (categories.isEmpty()) {
            item("none") {
                title()
                EmptyView("Nothing to discover yet", "Check back once Aurral can reach its sources.", Modifier.padding(vertical = 24.dp))
            }
        }
        categories.forEachIndexed { index, category ->
            item("cat:${category.id}") {
                val first = ways.isEmpty() && index == 0
                PlaylistShelf(category, above = title.takeIf { first }, primary = first)
            }
        }
    } }
}

/** The playlists the user keeps and adds songs to, as the Library's Playlists tab. Flows are on Home. */
@Composable
internal fun PlaylistGrid() {
    val nav = LocalNavigator.current
    val api = LocalApi.current
    val mine = query("playlists/status", staleMs = 15_000) { it.playlists() }
    val status = mine.data ?: return if (mine.error != null && !mine.loading) ErrorView(mine.error!!, mine::refresh) else Loading()
    val playlists = status.staticPlaylists
    val actions = rememberActions()
    RefreshOnPlaylistChange(mine)
    val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val keys = rememberGridKeys(state)
    ReportScrolled(state)
    val chrome = LocalLibraryChrome.current
    LazyVerticalGrid(
        modifier = keys.grid,
        columns = GridCells.Adaptive(170.dp),
        state = state,
        contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        item("new") {
            MediaCard(
                title = "New playlist",
                modifier = keys.item(0).reportRow(chrome, state, 0),
                subtitle = if (playlists.isEmpty()) "Then hold OK on songs to add them" else null,
                artwork = null,
                width = Dp.Unspecified,
                placeholder = Icons.Add,
                onClick = { actions.newPlaylist() },
                focusKey = "pl:new",
                primary = playlists.isEmpty(),
            )
        }
        itemsIndexed(playlists, key = { _, playlist -> playlist.id }) { index, playlist ->
            MediaCard(
                title = playlist.name,
                subtitle = listOfNotNull(songCount(playlist.trackCount), playlist.ownerUsername).joinToString(" · "),
                artwork = api.flowArtworkPath(playlist.id, playlist.artworkRevision),
                width = Dp.Unspecified,
                placeholder = Icons.Playlists,
                onClick = { nav.push(Route.Playlist(playlist.id, playlist.name, isFlow = false)) },
                onLongClick = { actions.playlistMenu(playlist) },
                // One past New playlist, which comes first.
                modifier = keys.item(index + 1).reportRow(chrome, state, index + 1),
                focusKey = "pl:static:${playlist.id}",
                primary = index == 0,
            )
        }
    }
}

/** Reads the playlists again after one was changed, here or from a song's menu. */
@Composable
private fun RefreshOnPlaylistChange(vararg queries: Query<*>) {
    val app = LocalApp.current
    val changes by app.playlistChanges.collectAsState()
    val seen = remember { changes }
    LaunchedEffect(changes) { if (changes != seen) queries.forEach { it.refresh() } }
}

private fun PlaylistJob.statusLabel(): String? = when (status) {
    "done", "saved" -> null
    "pending" -> "Queued"
    "downloading", "searching", "processing" -> "Downloading"
    "failed" -> "Failed"
    "blocked" -> "Blocked"
    "cancelled" -> "Cancelled"
    else -> status.replaceFirstChar { it.uppercase() }.ifBlank { null }
}

@Composable
fun PlaylistScreen(route: Route.Playlist) {
    val actions = rememberActions()
    val api = LocalApi.current
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val session = LocalSession.current
    val status = query("playlists/status", staleMs = 15_000) { it.playlists() }
    val jobs = query("playlist/${route.id}", staleMs = 10_000) { it.playlistJobs(route.id) }
    var running by remember { mutableStateOf(false) }

    val flow = status.data?.flows?.firstOrNull { it.id == route.id }
    val playlist = status.data?.staticPlaylists?.firstOrNull { it.id == route.id }
    val recordHistory = flow?.recordHistory ?: playlist?.recordHistory ?: true
    // Songs taken out or moved show so at once, before the server has done it.
    var removed by remember { mutableStateOf(emptySet<String>()) }
    var order by remember { mutableStateOf<List<String>?>(null) }
    var saveOrder by remember { mutableStateOf<Job?>(null) }
    RefreshOnPlaylistChange(status, jobs)
    // Only how this TV shows and plays it; the playlist keeps its own order.
    val sortButton = remember { FocusRequester() }
    val giveFocus = rememberFocusGiver()
    val sortKey = "playlist/${route.id}"
    var sort by remember { mutableStateOf(app.store.libraryFilter(sortKey)) }
    val hasDates = jobs.data.orEmpty().any { it.addedAt != null }
    val byDate = hasDates && sort.sort == "added"
    val list = remember(jobs.data, removed, order, byDate, sort) {
        val places = order?.withIndex()?.associate { (place, id) -> id to place }
        jobs.data.orEmpty().filterNot { it.id in removed }.let { left ->
            if (places == null) left else left.sortedBy { places[it.id] ?: Int.MAX_VALUE }
        }.let { if (byDate) it.byAdded(newestFirst = sort.direction == "desc") else it }
    }
    val dates = remember(list) {
        val format = DateFormat.getDateInstance(DateFormat.MEDIUM)
        list.map { job -> job.addedAt?.let { format.format(Date(it)) } }
    }
    val tracks = list.map { it.toTrack(recordHistory) }
    val labels = list.associate { "job:${it.id}" to it.statusLabel() }
    val busy = list.any { it.status in setOf("pending", "downloading", "searching", "processing") }

    // While songs are still being fetched, check on them every ten seconds.
    LaunchedEffect(busy || running) {
        while (busy || running) {
            delay(10_000)
            jobs.refresh()
            running = false
        }
    }

    val data = jobs.data ?: return if (jobs.error != null) ErrorView(jobs.error!!, jobs::refresh) else Loading(holdFocus = true)
    val ready = tracks.count { it.isPlayable }
    val pending = list.size - ready
    val menu = LocalMenu.current
    val editable = playlist?.takeIf { session.user?.canOpenPlaylists != false }

    fun remove(job: PlaylistJob) {
        removed = removed + job.id
        app.scope.launch {
            try {
                api.removeFromPlaylist(route.id, job.id)
                actions.toast("Removed ${job.trackName}")
                app.playlistsChanged()
            } catch (e: Exception) {
                removed = removed - job.id
                actions.toast("Couldn't remove it. ${e.friendly()}")
            }
        }
    }

    fun moveTo(id: String, to: Int) {
        val ids = (order ?: jobs.data.orEmpty().map { it.id }).filterNot { it in removed }.toMutableList()
        if (!ids.remove(id)) return
        ids.add(to.coerceIn(0, ids.size), id)
        order = ids
        // Several moves in a row are saved once, as they end up.
        saveOrder?.cancel()
        saveOrder = app.scope.launch {
            delay(800)
            try {
                api.reorderPlaylist(route.id, ids)
                app.playlistsChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                order = null
                actions.toast("Couldn't move it. ${e.friendly()}")
            }
        }
    }

    // Up and down leave the menu open, to move a song several places.
    fun moveMenu(job: PlaylistJob, at: Int, last: Int, movedDown: Boolean = false) {
        fun step(to: Int, stay: Boolean) {
            moveTo(job.id, to)
            if (stay) moveMenu(job, to, last, movedDown = to > at)
        }
        val up = MenuItem("Up", Icons.Up) { step(at - 1, stay = true) }.takeIf { at > 0 }
        val down = MenuItem("Down", Icons.Down) { step(at + 1, stay = true) }.takeIf { at < last }
        menu.show(
            "${job.trackName} is number ${at + 1} of ${last + 1}",
            // The way it was just moved comes first, so pressing OK again keeps going.
            (if (movedDown) listOfNotNull(down, up) else listOfNotNull(up, down)) + listOfNotNull(
                MenuItem("To the top", Icons.Move) { step(0, stay = false) }.takeIf { at > 0 },
                MenuItem("To the end", Icons.Move) { step(last, stay = false) }.takeIf { at < last },
                MenuItem("Done", Icons.Check) {},
            ),
        )
    }

    fun editItems(index: Int): List<MenuItem> {
        if (editable == null || editable.isSynced) return emptyList()
        val job = list[index]
        return listOfNotNull(
            MenuItem("Move", Icons.Move) { moveMenu(job, index, list.lastIndex) }.takeIf { list.size > 1 && !byDate },
            MenuItem("Remove from playlist", Icons.Delete) { remove(job) },
        )
    }

    StillWhenVisibleScrolling { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item("header") {
            DetailHeader(
                artwork = route.artworkUrl ?: api.flowArtworkPath(route.id, flow?.artworkRevision ?: playlist?.artworkRevision),
                eyebrow = if (route.isFlow) "Flow" else "Playlist",
                title = flow?.name ?: playlist?.name ?: route.name,
                subtitle = playlist?.ownerUsername?.let { "By $it" },
                placeholder = Icons.Playlists,
                detail = listOfNotNull(
                    songCount(list.size),
                    totalLength(tracks),
                    if (pending > 0) "$pending not ready yet" else null,
                    if (!recordHistory) "Not saved to listening history" else null,
                ).joinToString(" · "),
            ) {
                ActionButton("Play", Icons.Play, { actions.play(tracks) }, emphasized = true, enabled = ready > 0, focusKey = "playlist:play", primary = true)
                ActionButton("Shuffle", Icons.Shuffle, { actions.play(tracks, shuffle = true) }, enabled = ready > 0, focusKey = "playlist:shuffle")
                if (actions.canPlaylistRadio) {
                    val name = flow?.name ?: playlist?.name ?: route.name
                    ActionButton("Radio", Icons.Radio, { actions.radio(name, playlistId = route.id) }, enabled = list.isNotEmpty(), focusKey = "playlist:radio")
                }
                if (hasDates && list.size > 1) {
                    val orders = listOf(
                        "Playlist order" to LibraryFilter(),
                        "Newest added first" to LibraryFilter(sort = "added", direction = "desc"),
                        "Oldest added first" to LibraryFilter(sort = "added", direction = "asc"),
                    )
                    val now = orders.firstOrNull { it.second == sort } ?: orders.first()
                    // Short, for all the buttons to fit on one line.
                    val label = if (!byDate) "Sort" else if (sort.direction == "desc") "Newest first" else "Oldest first"
                    ActionButton(label, Icons.Sort, {
                        menu.show("Order of songs", orders.map { (label, choice) ->
                            MenuItem(label, if (choice == now.second) Icons.Check else null) {
                                sort = choice
                                app.store.saveLibraryFilter(sortKey, choice)
                                giveFocus(sortButton)
                            }
                        })
                    }, Modifier.focusRequester(sortButton), focusKey = "playlist:sort")
                }
                if (editable != null && editable.isManagedBy(session.user)) {
                    ActionButton(null, Icons.Edit, { actions.renamePlaylist(editable) }, Modifier.semantics { contentDescription = "Rename" }, focusKey = "playlist:rename")
                    ActionButton(null, Icons.Delete, { actions.deletePlaylist(editable) { if (nav.current == route) nav.pop() } }, Modifier.semantics { contentDescription = "Delete" }, focusKey = "playlist:delete")
                }
                if (flow != null && session.user?.canOpenPlaylists == true) {
                    ActionButton(
                        if (running) "Refreshing…" else "Refresh flow",
                        Icons.Refresh,
                        {
                            actions.launch("Couldn't refresh the flow.") {
                                api.runFlow(flow.id)
                                running = true
                                app.cache.invalidate("${api.serverUrl}|playlist")
                                actions.toast("Aurral is refreshing ${flow.name}.")
                            }
                        },
                        enabled = !running,
                        focusKey = "playlist:run",
                    )
                }
            }
        }
        if (list.isEmpty()) {
            item("empty") {
                EmptyView(
                    "Nothing here yet",
                    if (route.isFlow) "Aurral fills a flow when it runs. Choose Refresh flow to run it now." else "Hold OK on any song or album and choose Add to playlist.",
                )
            }
        }
        trackList(
            "playlisttrack",
            tracks,
            numbered = true,
            onPlay = { index -> if (tracks[index].isPlayable) actions.play(tracks, index) else actions.trackMenu(tracks[index], extra = editItems(index)) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it, editItems(it)) },
            showAlbum = true,
            status = { labels[it.key] },
            added = { dates[it] },
        )
    } }
}

@Composable
fun BrowsePlaylistScreen(route: Route.BrowsePlaylist) {
    val actions = rememberActions()
    val api = LocalApi.current
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val session = LocalSession.current
    val loaded = query("browse/${route.provider}/${route.id}", staleMs = 5 * 60_000) { it.browsePlaylist(route.provider, route.id) }
    var savedId by remember { mutableStateOf<String?>(null) }

    val playlist = loaded.data ?: return if (loaded.error != null) ErrorView(loaded.error!!, loaded::refresh) else Loading(holdFocus = true)
    val tracks = playlist.tracks.mapIndexed { index, track -> track.toTrack(index) }
    val owned = playlist.tracks.count { it.owned != null }
    val libraryId = savedId ?: playlist.libraryPlaylistId
    val name = playlist.name.ifBlank { route.name }

    StillWhenVisibleScrolling { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item("header") {
            DetailHeader(
                artwork = playlist.artworkUrl ?: route.artworkUrl,
                eyebrow = "Playlist",
                title = name,
                subtitle = playlist.curator,
                placeholder = Icons.Playlists,
                detail = listOfNotNull(
                    songCount(tracks.size),
                    "$owned in your Library",
                    playlist.description?.takeIf { it.isNotBlank() },
                ).joinToString(" · "),
            ) {
                ActionButton("Play", Icons.Play, { actions.play(tracks) }, emphasized = true, focusKey = "browse:play", primary = true)
                ActionButton("Shuffle", Icons.Shuffle, { actions.play(tracks, shuffle = true) }, focusKey = "browse:shuffle")
                if (libraryId != null) {
                    ActionButton("Open in Library", Icons.Library, {
                        nav.push(Route.Playlist(libraryId, name, isFlow = false, artworkUrl = playlist.artworkUrl))
                    }, focusKey = "browse:open")
                } else if (session.user?.canOpenPlaylists == true) {
                    ActionButton("Save to Library", Icons.Add, {
                        actions.launch("Couldn't save the playlist.") {
                            val result = api.saveBrowsePlaylist(route.provider, route.id)
                            savedId = result.playlistId.ifBlank { null }
                            app.cache.invalidate("${api.serverUrl}|playlists")
                            actions.toast(
                                if (result.alreadyAdded) "$name is already in your Library."
                                else "Saved $name. Aurral will fetch the songs you don't have.",
                            )
                        }
                    }, focusKey = "browse:save")
                }
            }
        }
        trackList(
            "browsetrack",
            tracks,
            numbered = true,
            onPlay = { index -> actions.play(tracks, index) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it) },
            showAlbum = true,
        )
    } }
}
