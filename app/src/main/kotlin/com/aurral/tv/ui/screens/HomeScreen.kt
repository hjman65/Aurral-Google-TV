package com.aurral.tv.ui.screens

import com.aurral.tv.ui.components.TitleTop
import com.aurral.tv.ui.components.startAtPrimary
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.ApiException
import com.aurral.tv.core.DiscoverArtist
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.normalizeDiscoverLayout
import com.aurral.tv.core.artistImagePath
import com.aurral.tv.core.deviceLabel
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.friendly
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.ActionCard
import com.aurral.tv.ui.components.LocalFocusMemory
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.components.SectionAtTopScrolling
import com.aurral.tv.ui.components.wholeSection
import com.aurral.tv.ui.components.coverAboveSection
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions

/**
 * Rows of what to play next: pick up where another device left off, radio,
 * what was played and added lately, flows, Aurral's playlists for the listener, and
 * its recommendations. Rows with nothing in them stay hidden.
 */
@Composable
fun HomeScreen() {
    val session = LocalSession.current
    val app = LocalApp.current
    val player = LocalPlayer.current
    val nav = LocalNavigator.current
    val actions = rememberActions()

    val savedQueue = query("play-queue", staleMs = 15_000) { it.playQueue() }
    // The first card of Start listening takes focus, but which card is first
    // (resume, now playing or Your Radio) is known only once the saved queue
    // and the player have loaded; until then nothing claims focus, so it
    // doesn't land on Your Radio and stay there when a card arrives in front.
    val waitedLong by produceState(false) { delay(2_500); value = true }
    val startKnown = waitedLong || (!savedQueue.loading && player.connected)
    val played = query("albums/played") { api -> api.library("albums", pageSize = 24, sort = "played", direction = "asc").albums }
    val plays by app.playsTaken.collectAsState()
    val playsShown = remember { intArrayOf(plays) }
    LaunchedEffect(plays) {
        if (plays == playsShown[0]) return@LaunchedEffect
        playsShown[0] = plays
        played.refresh()
    }
    val added = query("albums/newest") { api -> api.library("albums", pageSize = 24, sort = "newest", direction = "asc").albums }
    val madeForYou = query("made-for-you", staleMs = 10 * 60_000) { it.madeForYou().all }
    // Daily mixes also come with the full Browse shelf; Made for you shows both.
    // Aurral's own playlists are picks to explore instead, and its mixes all come with Made for you.
    val aurrals = session.hasFeature("nativePlaylists")
    val forYou = query(if (aurrals) "browse/none" else "browse/shelf", staleMs = 10 * 60_000) { if (aurrals) null else it.browseShelf() }
    val discover = query("discover", staleMs = 10 * 60_000) { it.discover() }
    val playlists = query("playlists") { api -> if (session.user?.canOpenPlaylists == false) null else api.playlists() }
    val browse = query(if (aurrals) "browse/picks" else "browse/featured", staleMs = 60 * 60_000) { if (aurrals) it.aurralPicks() else it.browseShelf(featured = true) }
    // The account's Discover layout, shared with the web app and Pocket, orders
    // and hides the rows that come from it.
    val layout = query("discover-layout", staleMs = 5 * 60_000) { it.discoverLayout() }
    val sections = (layout.data ?: normalizeDiscoverLayout(null)).filter { it.enabled }.map { it.id }

    // Both of the Library's own rows failing means the server is out of reach,
    // rather than one row having a bad day. Home tries again by itself.
    val problem = played.error?.takeIf { added.error != null }
    fun retry() = listOf(savedQueue, played, added, madeForYou, forYou, discover, playlists, browse, layout).forEach { it.refresh() }
    LaunchedEffect(problem != null) {
        while (problem != null) {
            delay(15_000)
            retry()
        }
    }
    if (problem != null && played.data == null && added.data == null) {
        ServerProblem(problem, session.serverUrl, onRetry = ::retry)
        return
    }

    // Calendar rather than java.time, which Android 7 lacks.
    val greeting = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }

    val listState = rememberLazyListState()
    SectionAtTopScrolling { LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().startAtPrimary().coverAboveSection(listState),
        // Tight enough that the first row of albums shows its titles and artists without scrolling.
        contentPadding = PaddingValues(top = TitleTop, bottom = 240.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val greetingRow: @Composable () -> Unit = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            ) {
                Text(
                    session.user?.username?.let { "$greeting, $it" } ?: greeting,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
                Text(
                    session.serverUrl.removePrefix("http://").removePrefix("https://"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AurralColors.Subtle,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }

        val problemRow: (@Composable () -> Unit)? = if (problem == null) null else {
            {
                Text(
                    "Can't reach your server, so this may be out of date. Trying again…",
                    style = MaterialTheme.typography.titleSmall,
                    color = AurralColors.Warning,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
                )
            }
        }

        item("start") { Column(Modifier.wholeSection(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            greetingRow()
            problemRow?.invoke()
            Shelf("Start listening") {
                val queue = savedQueue.data
                if (queue != null && queue.tracks.isNotEmpty() && !player.hasQueue) {
                    val track = queue.tracks.getOrNull(queue.currentIndex) ?: queue.tracks.first()
                    item("resume") {
                        ActionCard(
                            title = "Pick up where you left off",
                            subtitle = "${track.title} · ${track.artist}" + (queue.changedBy.takeIf { it.isNotBlank() }?.let { "\nFrom ${deviceLabel(it)}" } ?: ""),
                            icon = Icons.Play,
                            artwork = track.artworkUrl,
                            onClick = {
                                val tracks = queue.tracks.map { it.toTrack() }
                                // From this TV, shuffle can still draw from all of what it came from,
                                // also when a phone has had the queue since.
                                val source = if (queue.changedBy == app.connectWriterId) app.store.queueSource else app.store.queueSourceOf(tracks.map { it.key })
                                player.play(tracks, queue.currentIndex, startPositionMs = queue.positionMs, source = source)
                                nav.push(Route.NowPlaying)
                            },
                            focusKey = "resume",
                            primary = true,
                        )
                    }
                }
                if (player.hasQueue) {
                    item("now") {
                        ActionCard(
                            title = player.current?.title ?: "Now playing",
                            subtitle = player.current?.artist,
                            icon = Icons.Play,
                            artwork = player.current?.artworkUrl,
                            onClick = { nav.push(Route.NowPlaying) },
                            focusKey = "now",
                            primary = true,
                        )
                    }
                }
                item("radio") {
                    ActionCard(
                        title = "Your Radio",
                        subtitle = "Endless music like what you've played lately",
                        icon = Icons.Radio,
                        onClick = { startYourRadio(actions) },
                        focusKey = "radio",
                        primary = startKnown && !player.hasQueue && (queue == null || queue.tracks.isEmpty()),
                    )
                }
                item("shuffle") {
                    ActionCard(
                        title = "Shuffle your Library",
                        subtitle = "Everything, in any order",
                        icon = Icons.Shuffle,
                        onClick = { shuffleLibrary(actions) },
                        focusKey = "shuffle",
                    )
                }
            }
        } }

        albumShelf("played", "Recently played", played.data)

        val yours = playlists.data
        if (yours != null && yours.flows.isNotEmpty()) {
            item("flows") {
                Shelf("Flows", Modifier.wholeSection()) {
                    items(yours.flows, key = { it.id }) { flow ->
                        MediaCard(
                            title = flow.name,
                            subtitle = listOfNotNull(
                                if (flow.enabled) null else "Paused",
                                yours.flowStats[flow.id]?.done?.takeIf { it > 0 }?.let { songCount(it) },
                            ).joinToString(" · ").ifEmpty { "Flow" },
                            artwork = "/api/playlists/artwork/${flow.id}" + (flow.artworkRevision?.let { "?v=$it" } ?: ""),
                            placeholder = Icons.Playlists,
                            onClick = { nav.push(Route.Playlist(flow.id, flow.name, isFlow = true)) },
                            focusKey = "flow:${flow.id}",
                        )
                    }
                }
            }
        }
        if (yours != null && yours.staticPlaylists.isNotEmpty()) {
            item("yours") {
                Shelf("Your playlists", Modifier.wholeSection()) {
                    items(yours.staticPlaylists, key = { "p:${it.id}" }) { playlist ->
                        MediaCard(
                            title = playlist.name,
                            subtitle = "${playlist.trackCount} songs",
                            artwork = "/api/playlists/artwork/${playlist.id}" + (playlist.artworkRevision?.let { "?v=$it" } ?: ""),
                            placeholder = Icons.Playlists,
                            onClick = { nav.push(Route.Playlist(playlist.id, playlist.name, isFlow = false)) },
                            focusKey = "yours:p:${playlist.id}",
                        )
                    }
                }
            }
        }

        val recommended = discover.data?.recommendations.orEmpty().filter { it.id != null }
        val popular = discover.data?.globalTop.orEmpty().filter { it.id != null }
        val mixes = (madeForYou.data.orEmpty() + forYou.data?.forYou.orEmpty()).distinctBy { "${it.provider}:${it.id}" }
            .takeIf { madeForYou.data != null || forYou.data != null }
        val mixKeys = mixes.orEmpty().map { "${it.provider}:${it.id}" }.toSet()
        sections.forEach { section ->
            when (section) {
                "recentlyAdded" -> albumShelf("added", "Recently added", added.data)
                "madeForYou" -> playlistShelf("made", "Made for you", mixes)
                "playlists" -> playlistShelf("browse", "Playlists to explore", browse.data?.forYou?.filterNot { mixKeys.contains("${it.provider}:${it.id}") })
                "recommended" -> recommendedShelf(recommended)
                "globalTop" -> popularShelf(popular)
            }
        }

        if (played.data?.isEmpty() == true && added.data?.isEmpty() == true) {
            item("empty") {
                Text(
                    "Your Library is empty. Add music in Aurral, or search for an artist to request their albums.",
                    style = MaterialTheme.typography.titleMedium,
                    color = AurralColors.Subtle,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
                )
            }
        }
    } }
}

/** In place of Home when nothing could be loaded: what's wrong, and what to do about it. */
@Composable
private fun ServerProblem(error: Throwable, serverUrl: String, onRetry: () -> Unit) {
    val switch = switchUserMenu()
    // When the server answers, Home's first card takes focus from these buttons.
    val focus = LocalFocusMemory.current
    DisposableEffect(focus) { onDispose { focus?.startOver() } }
    val offline = (error as? ApiException)?.status == 0
    Column(
        Modifier.fillMaxSize().padding(ScreenPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (offline) "Couldn't reach your server" else "Couldn't load your music", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(
            if (offline) "Aurral at $serverUrl isn't answering. Check that it's running and that this TV is online. Home keeps trying." else error.friendly(),
            style = MaterialTheme.typography.bodyLarge,
            color = AurralColors.Subtle,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp, bottom = 24.dp).widthIn(max = 560.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ActionButton("Try again", Icons.Refresh, onRetry, emphasized = true, focusKey = "home:retry", primary = true)
            ActionButton("Switch user or server", Icons.Person, switch, focusKey = "home:switch")
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.recommendedShelf(recommended: List<DiscoverArtist>) {
    if (recommended.isEmpty()) return
    item("recommended") {
        Shelf("Recommended for you", Modifier.wholeSection()) {
            items(recommended, key = { it.id!! }) { artist ->
                CatalogArtistCard(
                    mbid = artist.id!!,
                    name = artist.name,
                    image = artist.image ?: artist.imageUrl ?: artistImagePath(artist.id!!),
                    subtitle = artist.sourceArtist?.let { "Like $it" },
                    focusKey = "rec:${artist.id}",
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.popularShelf(popular: List<DiscoverArtist>) {
    if (popular.isEmpty()) return
    item("popular") {
        Shelf("Popular now", Modifier.wholeSection()) {
            items(popular, key = { it.id!! }) { artist ->
                CatalogArtistCard(artist.id!!, artist.name, artist.image ?: artist.imageUrl, null, "pop:${artist.id}")
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.albumShelf(key: String, title: String, albums: List<LibAlbum>?) {
    if (albums.isNullOrEmpty()) return
    item(key) {
        Shelf(title, Modifier.wholeSection()) {
            items(albums, key = { it.id }) { album -> AlbumCard(album, "$key:${album.id}") }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.playlistShelf(
    key: String,
    title: String,
    playlists: List<com.aurral.tv.core.BrowsePlaylistSummary>?,
) {
    if (playlists.isNullOrEmpty()) return
    item(key) {
        Shelf(title, Modifier.wholeSection()) {
            items(playlists, key = { "${it.provider}:${it.id}" }) { playlist ->
                BrowsePlaylistCard(playlist, "$key:${playlist.provider}:${playlist.id}")
            }
        }
    }
}

/** Radio from the Library songs played last, as Autoplay seeds it; before any play, a shuffle. */
fun startYourRadio(actions: com.aurral.tv.ui.Actions) {
    actions.playLoaded("Couldn't start Your Radio.") { api -> yourRadio(api, actions.newSongEvery) }
}

internal suspend fun yourRadio(api: com.aurral.tv.core.AurralApi, newSongEvery: Int): List<com.aurral.tv.core.Track> {
    val recent = api.library("tracks", pageSize = 5, sort = "played", direction = "asc", availableOnly = true).tracks
    return if (recent.isEmpty()) api.randomLibraryTracks().map { it.toTrack() }
    else api.radio(trackIds = recent.map { it.id }, limit = 50, newSongEvery = newSongEvery)
}

/** Shuffles the Library, or the part of it [source] picks. */
fun shuffleLibrary(actions: com.aurral.tv.ui.Actions, source: LibrarySource = LibrarySource()) {
    actions.playLoaded("Couldn't shuffle your Library.", shuffle = true, source = source) { api -> api.randomLibraryTracks(source).map { it.toTrack() } }
}
