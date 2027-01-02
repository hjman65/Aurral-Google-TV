package com.aurral.tv.ui.screens

import com.aurral.tv.ui.components.LocalCompactButtons
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibTrack
import com.aurral.tv.core.ReleaseGroupDetails
import com.aurral.tv.core.Track
import com.aurral.tv.core.withPreview
import com.aurral.tv.core.favoriteEntityId
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.Artwork
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.StillWhenVisibleScrolling
import com.aurral.tv.ui.components.TrackRow
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions

/** The top of a detail page: art on the left, then a label, the title, a line of facts and the buttons. */
@Composable
fun DetailHeader(
    artwork: String?,
    eyebrow: String,
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    round: Boolean = false,
    placeholder: ImageVector = if (round) Icons.Person else Icons.Album,
    artSize: Dp = 220.dp,
    detail: String? = null,
    buttons: @Composable RowScope.() -> Unit,
) {
    // Android TV scrolls a list so the focused button sits a third of the way down,
    // which pushed the top of the header off the screen. When focus arrives here,
    // the whole header is brought into view instead, which scrolls back to the top.
    val keepInView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Row(
        modifier
            .bringIntoViewRequester(keepInView)
            .onFocusChanged { if (it.hasFocus) scope.launch { delay(60); keepInView.bringIntoView() } }
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 28.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Artwork(
            artwork,
            Modifier.size(artSize),
            sizeHint = artSize,
            placeholder = placeholder,
            shape = if (round) CircleShape else RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.width(36.dp))
        Column(Modifier.weight(1f)) {
            Text(eyebrow.uppercase(), style = MaterialTheme.typography.labelMedium, color = AurralColors.Brand)
            Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.titleMedium, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = AurralColors.Tertiary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth(0.8f),
                )
            }
            Spacer(Modifier.height(18.dp))
            // Small enough for a line of them beside the cover; more than fit go on to a second.
            CompositionLocalProvider(LocalCompactButtons provides true) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
            }
        }
    }
}

/** A numbered track list under a header, as album, playlist and Browse pages show it. */
fun LazyListScope.trackList(
    keyPrefix: String,
    tracks: List<Track>,
    numbered: Boolean,
    onPlay: (Int) -> Unit,
    onMenu: (Int) -> Unit,
    showAlbum: Boolean = false,
    status: (Track) -> String? = { null },
    added: (Int) -> String? = { null },
) {
    itemsIndexed(tracks, key = { index, track -> "$keyPrefix:$index:${track.key}" }) { index, track ->
        Box(Modifier.padding(start = ScreenPadding - 14.dp, end = ScreenPadding)) {
            TrackRow(
                track,
                onClick = { onPlay(index) },
                onLongClick = { onMenu(index) },
                number = if (numbered) index + 1 else null,
                showAlbum = showAlbum,
                focusKey = "$keyPrefix:$index",
                status = status(track),
                added = added(index),
            )
        }
    }
}

fun totalLength(tracks: List<Track>): String? {
    val ms = tracks.sumOf { it.durationMs ?: 0L }
    if (ms <= 0) return null
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}

fun songCount(count: Int) = if (count == 1) "1 song" else "$count songs"

@Composable
fun AlbumScreen(route: Route.Album) {
    when {
        route.albumId != null -> LibraryAlbum(route.albumId, route)
        route.releaseGroupMbid != null -> CatalogAlbum(route.releaseGroupMbid, route)
        else -> EmptyView("Album not found")
    }
}

private data class LoadedAlbum(val album: LibAlbum?, val tracks: List<Track>)

/** Sorts by disc, then track number, on this album. */
private fun List<LibTrack>.inAlbumOrder(albumId: String) = sortedWith(
    compareBy<LibTrack>(
        { track -> track.albums.firstOrNull { it.albumId == albumId }?.discNumber ?: 1 },
        { track -> track.albums.firstOrNull { it.albumId == albumId }?.trackNumber ?: Int.MAX_VALUE },
    ),
)

@Composable
private fun LibraryAlbum(albumId: String, route: Route.Album) {
    val actions = rememberActions()
    val nav = LocalNavigator.current
    val favorites = LocalApp.current.favorites
    val loaded = query("album/$albumId", staleMs = 30_000) { api ->
        val album = api.album(albumId)
        LoadedAlbum(album, api.albumTracks(albumId).inAlbumOrder(albumId).map { it.toTrack(album, albumId) })
    }
    val data = loaded.data ?: return if (loaded.error != null) ErrorView(loaded.error!!, loaded::refresh) else Loading(holdFocus = true)
    val album = data.album
    val wholeSongs = LocalSession.current.hasFeature("fullPreviews")
    // Missing songs have previews. Ones Aurral finds none for stop offering it when checked.
    val checked = if (data.tracks.all { it.isPlayable }) null
    else query("album/previews/$albumId", staleMs = 10 * 60_000) { api ->
        api.withoutMissingPreviews(data.tracks.filter { !it.isPlayable }.map { it.withPreview() }, wholeSongs).filter { !it.isPlayable }.map { it.key }
    }
    val without = checked?.data.orEmpty()
    val tracks = remember(data.tracks, without) { data.tracks.map { if (it.key in without) it else it.withPreview() } }
    // The album plays what there is of it; previews only stand in when that is nothing.
    val files = tracks.filter { it.streamPath != null }
    val playing = files.ifEmpty { tracks }
    val favoriteId = album?.identityKey?.let { favoriteEntityId("album", it) }
    val missing = tracks.size - files.size
    val artistMbid = tracks.firstNotNullOfOrNull { it.artistMbid } ?: route.artistMbid

    StillWhenVisibleScrolling { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item("header") {
            DetailHeader(
                artwork = album?.coverUrl,
                eyebrow = "Album",
                title = album?.displayTitle ?: route.title,
                subtitle = album?.albumArtist ?: route.artist,
                detail = listOfNotNull(
                    album?.year,
                    songCount(tracks.size),
                    totalLength(tracks),
                    if (missing > 0) "$missing not downloaded yet" else null,
                ).joinToString(" · "),
            ) {
                ActionButton(if (files.isEmpty() && tracks.any { it.isPlayable }) "Play previews" else "Play", Icons.Play, { actions.play(playing) }, emphasized = true, focusKey = "album:play", primary = true)
                ActionButton("Shuffle", Icons.Shuffle, { actions.play(playing, shuffle = true) }, focusKey = "album:shuffle")
                ActionButton("Radio", Icons.Radio, { actions.radio(album?.displayTitle ?: route.title, albumIds = listOf(albumId)) }, focusKey = "album:radio")
                if (album != null && missing > 0 && actions.canDownloadMissing(album, artistMbid)) {
                    ActionButton("Download missing", Icons.Download, {
                        actions.downloadMissing(album, artistMbid, album.albumArtist ?: route.artist)
                    }, focusKey = "album:missing")
                }
                if (favoriteId != null) {
                    val starred = favoriteId in favorites
                    ActionButton(
                        null,
                        if (starred) Icons.Favorite else Icons.FavoriteBorder,
                        { actions.toggleFavorite(favoriteId, album.displayTitle) },
                        focusKey = "album:favorite",
                        tint = if (starred) AurralColors.Brand else null,
                    )
                }
                val artistId = album?.artistId
                if (artistId != null) {
                    ActionButton(null, Icons.Person, {
                        nav.push(Route.Artist(libraryId = artistId, name = album.albumArtist ?: route.artist))
                    }, focusKey = "album:artist")
                }
                if (album != null) ActionButton(null, Icons.Info, { actions.aboutAlbum(album, tracks) }, focusKey = "album:about")
            }
        }
        if (tracks.isEmpty()) item("empty") { EmptyView("No songs on this album yet") }
        trackList(
            "albumtrack",
            tracks,
            numbered = true,
            onPlay = { index ->
                val track = tracks[index]
                when {
                    track.streamPath != null -> actions.play(files, files.indexOf(track))
                    track.isPlayable -> actions.play(tracks, index)
                    else -> actions.trackMenu(track)
                }
            },
            onMenu = { actions.trackMenu(tracks[it], tracks, it) },
            status = { if (it.isPlayable) null else "Missing" },
        )
    } }
}

private data class LoadedRelease(val release: ReleaseGroupDetails, val tracks: List<Track>, val libraryAlbumId: String?, val status: String?)

/** An album Aurral knows from MusicBrainz. If it is in the Library, the Library album shows instead. */
@Composable
private fun CatalogAlbum(mbid: String, route: Route.Album) {
    val actions = rememberActions()
    val api = LocalApi.current
    val session = LocalSession.current
    val nav = LocalNavigator.current
    var requested by remember { mutableStateOf<String?>(null) }
    val loaded = query("release/$mbid", staleMs = 60_000) { api ->
        val release = api.releaseGroup(mbid)
        val lookup = runCatching { api.albumLookup(listOf(mbid))[mbid] }.getOrNull()
        val tracks = runCatching { api.releaseGroupTracks(mbid) }.getOrDefault(emptyList())
            .sortedWith(compareBy({ it.discNumber }, { it.trackNumber }))
            .map { it.toTrack(release) }
        LoadedRelease(release, tracks, lookup?.libraryAlbumId?.takeIf { lookup.inLibrary }, lookup?.status?.takeIf { it.isNotBlank() })
    }
    val data = loaded.data ?: return if (loaded.error != null) ErrorView(loaded.error!!, loaded::refresh) else Loading(holdFocus = true)
    if (data.libraryAlbumId != null) return LibraryAlbum(data.libraryAlbumId, route)

    val release = data.release
    // The list shows at once; songs Aurral finds no preview for stop offering one when checked.
    val checked = query("release/previews/$mbid", staleMs = 10 * 60_000) { api -> api.withoutMissingPreviews(data.tracks, session.hasFeature("fullPreviews")) }
    val tracks = checked.data ?: data.tracks
    val artistMbid = release.artistMbid ?: route.artistMbid
    val title = release.title.ifBlank { route.title }
    val artistName = release.artistName.ifBlank { route.artist }
    val status = requested ?: data.status

    StillWhenVisibleScrolling { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item("header") {
            DetailHeader(
                artwork = release.coverUrl ?: releaseGroupCoverPath(mbid, artistName, title),
                eyebrow = release.primaryType ?: "Album",
                title = title,
                subtitle = artistName,
                detail = listOfNotNull(
                    release.firstReleaseDate?.take(4),
                    if (tracks.isNotEmpty()) songCount(tracks.size) else null,
                    totalLength(tracks),
                    "Not in your Library",
                ).joinToString(" · "),
            ) {
                val previews = tracks.filter { it.isPlayable }
                if (previews.isNotEmpty()) {
                    ActionButton("Play previews", Icons.Play, { actions.play(tracks) }, focusKey = "release:play", primary = !session.canRequestHere())
                }
                if (session.canRequestHere() && artistMbid != null) {
                    ActionButton(
                        status?.replaceFirstChar { it.uppercase() } ?: "Add to Library",
                        if (status != null) Icons.Check else Icons.Download,
                        {
                            actions.launch("Couldn't request the album.") {
                                val result = api.requestAlbum(mbid, title, artistMbid, artistName)
                                requested = result.status.ifBlank { "requested" }
                                actions.toast("Requested $title. Aurral will download it.")
                            }
                        },
                        emphasized = true,
                        enabled = status == null,
                        focusKey = "release:request",
                        primary = true,
                    )
                }
                if (artistMbid != null) {
                    ActionButton(null, Icons.Person, {
                        nav.push(Route.Artist(mbid = artistMbid, name = artistName))
                    }, focusKey = "release:artist")
                }
            }
        }
        if (!release.overview.isNullOrBlank()) {
            item("overview") {
                Text(
                    release.overview!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AurralColors.Subtle,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = ScreenPadding).padding(bottom = 16.dp).fillMaxWidth(0.75f),
                )
            }
        }
        if (tracks.isEmpty()) item("empty") { EmptyView("No track list yet", "MusicBrainz has no track list for this release.") }
        trackList(
            "releasetrack",
            tracks,
            numbered = true,
            onPlay = { index -> if (tracks[index].isPlayable) actions.play(tracks, index) else actions.trackMenu(tracks[index]) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it) },
        )
    } }
}

private fun com.aurral.tv.core.Session.canRequestHere() = user?.canRequest == true

