package com.aurral.tv.ui.screens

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.PlaylistJob
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.query
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.StillWhenVisibleScrolling
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions
import kotlinx.coroutines.delay

/** Ways to find new music: the user's flows first, then Browse playlists by category. Made for you lives on Home. */
@Composable
fun DiscoverScreen() {
    val nav = LocalNavigator.current
    val api = LocalApi.current
    val canOpenPlaylists = LocalSession.current.user?.canOpenPlaylists != false
    val mine = query("playlists/status", staleMs = 15_000) { if (canOpenPlaylists) it.playlists() else null }
    val browse = query("browse/shelf", staleMs = 10 * 60_000) { it.browseShelf() }

    val status = mine.data
    val flows = status?.flows.orEmpty()
    val categories = browse.data?.categories.orEmpty().filter { it.playlists.isNotEmpty() }
    if (flows.isEmpty() && browse.data == null) {
        val error = browse.error ?: mine.error
        return if (error != null && !browse.loading && !mine.loading) ErrorView(error, { mine.refresh(); browse.refresh() }) else Loading()
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 28.dp, bottom = 48.dp)) {
        item("title") {
            Text("Discover", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp))
        }
        if (flows.isNotEmpty()) {
            item("flows") {
                Shelf("Flows") {
                    items(flows, key = { it.id }) { flow ->
                        val stats = status?.flowStats?.get(flow.id)
                        MediaCard(
                            title = flow.name,
                            subtitle = listOfNotNull(
                                if (flow.enabled) "Flow" else "Flow · paused",
                                stats?.done?.takeIf { it > 0 }?.let { songCount(it) },
                            ).joinToString(" · "),
                            artwork = api.flowArtworkPath(flow.id, flow.artworkRevision),
                            placeholder = Icons.Playlists,
                            onClick = { nav.push(Route.Playlist(flow.id, flow.name, isFlow = true)) },
                            focusKey = "pl:flow:${flow.id}",
                            primary = flow == flows.first(),
                        )
                    }
                }
            }
        }
        val browseError = browse.error
        if (browse.data == null && browseError != null && !browse.loading) {
            item("browse-error") { ErrorView(browseError, browse::refresh, Modifier.padding(vertical = 24.dp)) }
        } else if (browse.data != null && categories.isEmpty() && flows.isEmpty()) {
            item("none") {
                EmptyView("Nothing to discover yet", "Make a flow in Aurral's web app, or check back once Aurral can reach its sources.", Modifier.padding(vertical = 24.dp))
            }
        }
        categories.forEachIndexed { index, category ->
            item("cat:${category.id}") {
                Shelf(category.name) {
                    items(category.playlists, key = { "${it.provider}:${it.id}" }) {
                        BrowsePlaylistCard(
                            it,
                            "pl:cat:${category.id}:${it.provider}:${it.id}",
                            primary = flows.isEmpty() && index == 0 && it == category.playlists.first(),
                        )
                    }
                }
            }
        }
    }
}

/** The playlists the user keeps and adds songs to, as the Library's Playlists tab. Flows are on Discover. */
@Composable
internal fun PlaylistGrid() {
    val nav = LocalNavigator.current
    val api = LocalApi.current
    val mine = query("playlists/status", staleMs = 15_000) { it.playlists() }
    val status = mine.data ?: return if (mine.error != null && !mine.loading) ErrorView(mine.error!!, mine::refresh) else Loading()
    val playlists = status.staticPlaylists
    if (playlists.isEmpty()) {
        return EmptyView("No playlists yet", "Make playlists in Aurral's web app, or save one from Discover.")
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(170.dp),
        contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        itemsIndexed(playlists, key = { _, playlist -> playlist.id }) { index, playlist ->
            MediaCard(
                title = playlist.name,
                subtitle = listOfNotNull(songCount(playlist.trackCount), playlist.ownerUsername).joinToString(" · "),
                artwork = api.flowArtworkPath(playlist.id, playlist.artworkRevision),
                width = Dp.Unspecified,
                placeholder = Icons.Playlists,
                onClick = { nav.push(Route.Playlist(playlist.id, playlist.name, isFlow = false)) },
                focusKey = "pl:static:${playlist.id}",
                primary = index == 0,
            )
        }
    }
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
    val session = LocalSession.current
    val status = query("playlists/status", staleMs = 15_000) { it.playlists() }
    val jobs = query("playlist/${route.id}", staleMs = 10_000) { it.playlistJobs(route.id) }
    var running by remember { mutableStateOf(false) }

    val flow = status.data?.flows?.firstOrNull { it.id == route.id }
    val playlist = status.data?.staticPlaylists?.firstOrNull { it.id == route.id }
    val recordHistory = flow?.recordHistory ?: playlist?.recordHistory ?: true
    val list = jobs.data.orEmpty()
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
    val pending = data.size - ready

    StillWhenVisibleScrolling { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item("header") {
            DetailHeader(
                artwork = route.artworkUrl ?: api.flowArtworkPath(route.id, flow?.artworkRevision ?: playlist?.artworkRevision),
                eyebrow = if (route.isFlow) "Flow" else "Playlist",
                title = flow?.name ?: playlist?.name ?: route.name,
                subtitle = playlist?.ownerUsername?.let { "By $it" },
                placeholder = Icons.Playlists,
                detail = listOfNotNull(
                    songCount(data.size),
                    totalLength(tracks),
                    if (pending > 0) "$pending not ready yet" else null,
                    if (!recordHistory) "Not saved to listening history" else null,
                ).joinToString(" · "),
            ) {
                ActionButton("Play", Icons.Play, { actions.play(tracks) }, emphasized = true, enabled = ready > 0, focusKey = "playlist:play", primary = true)
                ActionButton("Shuffle", Icons.Shuffle, { actions.play(tracks, shuffle = true) }, enabled = ready > 0, focusKey = "playlist:shuffle")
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
        if (data.isEmpty()) {
            item("empty") {
                EmptyView(
                    "Nothing here yet",
                    if (route.isFlow) "Aurral fills a flow when it runs. Choose Refresh flow to run it now." else "Add songs in Aurral's web app.",
                )
            }
        }
        trackList(
            "playlisttrack",
            tracks,
            numbered = true,
            onPlay = { index -> if (tracks[index].isPlayable) actions.play(tracks, index) else actions.trackMenu(tracks[index]) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it) },
            showAlbum = true,
            status = { labels[it.key] },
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
