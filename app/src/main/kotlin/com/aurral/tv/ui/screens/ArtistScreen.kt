package com.aurral.tv.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.runtime.remember
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.aurral.tv.ui.components.RailWidth
import coil3.compose.AsyncImage
import com.aurral.tv.playback.artworkUrl
import com.aurral.tv.ui.LocalApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibArtist
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.ReleaseGroup
import com.aurral.tv.core.artistImagePath
import com.aurral.tv.core.favoriteEntityId
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.toTrack
import com.aurral.tv.core.withPreview
import com.aurral.tv.data.HiddenRelease
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.SectionAtTopScrolling
import com.aurral.tv.ui.components.wholeSection
import com.aurral.tv.ui.components.coverAboveSection
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.components.SectionTitle
import androidx.compose.foundation.layout.Column
import com.aurral.tv.ui.components.TrackRow
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions

/** [notOwned] are the ids of those known not to be in the Library. */
private data class AppearsOn(val releases: List<ReleaseGroup>, val notOwned: Set<String>)

private data class LibrarySide(val artistId: String?, val artist: LibArtist?, val albums: List<LibAlbum>)

@Composable
fun ArtistScreen(route: Route.Artist) {
    val actions = rememberActions()
    val favorites = LocalApp.current.favorites

    // The Library side: the artist's albums, found by Library id or, failing that, by MBID.
    val library = query("artist/lib/${route.libraryId}/${route.mbid}", staleMs = 30_000) { api ->
        val id = route.libraryId ?: route.mbid?.let { mbid ->
            runCatching { api.artistLookup(mbid) }.getOrNull()?.takeIf { it.exists }?.libraryArtistId
        }
        if (id == null) LibrarySide(null, null, emptyList())
        else api.artistAlbums(id).let { (artist, albums) -> LibrarySide(id, artist, albums) }
    }
    val lib = library.data
    val mbid = route.mbid ?: lib?.artist?.mbid

    // The catalogue side, from MusicBrainz and Last.fm through Aurral. Each part may fail alone.
    val details = if (mbid != null) query("artist/details/$mbid", staleMs = 10 * 60_000) { api -> api.artistDetails(mbid) } else null
    val wholeSongs = LocalSession.current.hasFeature("fullPreviews")
    val popular = if (mbid != null) query("artist/popular/$mbid", staleMs = 10 * 60_000) { api ->
        api.withoutMissingPreviews(api.artistPreview(mbid, route.name).map { it.toTrack(route.name, mbid) })
    } else null
    // Looking for whole songs is slower, so the songs with only those join at the end, which leaves the rest in place.
    val withoutClip = popular?.data.orEmpty().filter { !it.isPlayable }
    val foundWhole = if (!wholeSongs || withoutClip.isEmpty()) null
    else query("artist/popular/whole/$mbid", staleMs = 10 * 60_000) { api ->
        api.withoutMissingPreviews(withoutClip.map { it.withPreview() }, wholeSongs = true).filter { it.isPlayable }
    }
    val popularSongs = popular?.data.orEmpty().filter { it.isPlayable }.let { clips ->
        clips + foundWhole?.data.orEmpty().filter { whole -> clips.none { it.key == whole.key } }
    }
    val deletions by LocalApp.current.libraryDeletions.collectAsState()
    val deletionsSeen = remember { deletions }
    LaunchedEffect(deletions) { if (deletions != deletionsSeen) popular?.refresh() }
    val similar = if (mbid != null) query("artist/similar/$mbid", staleMs = 10 * 60_000) { api -> api.similarArtists(mbid) } else null

    if (lib == null) {
        if (library.error != null && details?.data == null) return ErrorView(library.error!!, library::refresh)
        if (library.loading) return Loading(holdFocus = true)
    }
    val libraryId = lib?.artistId
    val albums = lib?.albums.orEmpty()
    val name = lib?.artist?.displayName ?: details?.data?.name?.takeIf { it.isNotBlank() } ?: route.name
    val favoriteId = lib?.artist?.identityKey?.let { favoriteEntityId("artist", it) }
    val inLibrary = albums.isNotEmpty()
    val ownedGroups = albums.mapNotNull { it.releaseGroupMbid }.toSet()
    val ownedTitles = albums.map { titleKey(it.displayTitle) }.toSet()
    val hiddenReleases by LocalApp.current.store.hiddenReleases.collectAsState()
    val hidden = remember(hiddenReleases, mbid) { hiddenReleases.filter { it.artistMbid == mbid }.mapTo(HashSet()) { it.releaseId } }
    val discography = details?.data?.releaseGroups.orEmpty()
        .filter { it.id !in hidden }
        .filter { it.id !in ownedGroups && titleKey(it.title) !in ownedTitles }
        .sortedByDescending { it.firstReleaseDate ?: "" }
    val catalogue = discography.groupBy { it.kind }
    val appearances = if (!LocalSession.current.hasFeature("artistAppearsOnTracks")) null
    else query("artist/lib/appearances/$libraryId/$mbid", staleMs = 30_000) { api -> api.artistAppearances(libraryId, mbid, name) }
    val appearsOn = if (mbid != null) query("artist/appears/$mbid", staleMs = 10 * 60_000) { api ->
        val releases = api.artistAppearsOn(mbid)
        // Those the Library has can't be hidden, nor can any when that isn't known.
        val lookup = runCatching { api.albumLookup(releases.map { it.id }) }.getOrNull()
        AppearsOn(releases, releases.mapNotNull { it.id.takeIf { id -> lookup?.get(id)?.inLibrary == false || lookup != null && id !in lookup } }.toSet())
    } else null
    val bio = details?.data?.let { it.bio ?: it.overview }?.takeIf { it.isNotBlank() }

    // Aurral calls every Library album an album, so its kind comes from the discography,
    // by release group or title; one the discography doesn't list is judged by its length.
    val allGroups = details?.data?.releaseGroups.orEmpty()
    val groupsById = allGroups.associateBy { it.id }
    val groupsByTitle = allGroups.groupBy { titleKey(it.title) }
    val owned = albums.groupBy { album ->
        val group = album.releaseGroupMbid?.let(groupsById::get)
            ?: album.mbid?.let(groupsById::get)
            ?: groupsByTitle[titleKey(album.displayTitle)]?.let { same -> same.firstOrNull { it.kind == kindByLength(album.trackCount) } ?: same.first() }
        group?.kind ?: kindByLength(album.trackCount)
    }
    // Only one kind needs no kind in its title.
    val ownedTitle: (ReleaseKind) -> String = { kind -> if (owned.size == 1) "In your Library" else "${kind.plural} in your Library" }

    // The list reaches under the side menu's strip, so the banner can run to the
    // screen's edge; everything else keeps its place through the start padding.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    SectionAtTopScrolling { LazyColumn(Modifier.fillMaxSize().underRail().coverAboveSection(listState), state = listState, contentPadding = PaddingValues(start = RailWidth, bottom = 240.dp)) {
        item("header") {
            val artwork = lib?.artist?.coverUrl ?: mbid?.let { artistImagePath(it) }
            Box(Modifier.wholeSection()) {
                ArtistBanner(artwork, Modifier.matchParentSize().layout { measurable, constraints ->
                    // Back out over the list's start padding, to the screen's edge.
                    val rail = RailWidth.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth + rail, constraints.maxHeight))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-rail, 0) }
                })
                DetailHeader(
                    artwork = artwork,
                    modifier = Modifier.padding(top = 36.dp),
                    eyebrow = "Artist",
                    title = name,
                    subtitle = details?.data?.genres?.take(3)?.joinToString(", ")?.replaceFirstChar { it.uppercase() },
                    round = true,
                    detail = bio?.let { if (inLibrary) "${albumCount(albums.size)} in your Library · $it" else it }
                        ?: if (inLibrary) "${albumCount(albums.size)} in your Library" else "Not in your Library",
                ) {
                    if (inLibrary && libraryId != null) {
                        val load: suspend (com.aurral.tv.core.AurralApi) -> List<com.aurral.tv.core.Track> = { api ->
                            api.artistQueue(mbid ?: libraryId).map { it.toTrack() }
                        }
                        ActionButton("Play", Icons.Play, { actions.playLoaded(load = load) }, emphasized = true, focusKey = "artist:play", primary = true)
                        ActionButton("Shuffle", Icons.Shuffle, { actions.playLoaded(shuffle = true, load = load) }, focusKey = "artist:shuffle")
                        ActionButton("Radio", Icons.Radio, {
                            actions.radio(name, artists = listOf(RadioArtist(libraryId, mbid, name)))
                        }, focusKey = "artist:radio")
                    } else {
                        ActionButton("Play top songs", Icons.Play, { actions.play(popularSongs) }, enabled = popularSongs.isNotEmpty(), emphasized = true, focusKey = "artist:previews", primary = true)
                    }
                    if (favoriteId != null) {
                        val starred = favoriteId in favorites
                        ActionButton(
                            null,
                            if (starred) Icons.Favorite else Icons.FavoriteBorder,
                            { actions.toggleFavorite(favoriteId, name) },
                            focusKey = "artist:favorite",
                            tint = if (starred) AurralColors.Brand else null,
                        )
                    }
                    if (inLibrary && libraryId != null) {
                        ActionButton(null, Icons.Info, { actions.aboutArtist(libraryId, name, albums) }, focusKey = "artist:about")
                    }
                }
            }
        }

        for (kind in ReleaseKind.entries) {
            val list = owned[kind] ?: continue
            item("library:$kind") {
                Shelf(ownedTitle(kind), Modifier.wholeSection()) {
                    items(list, key = { it.id }) { AlbumCard(it, "artist:album:${it.id}", showArtist = false, artistMbid = mbid) }
                }
            }
        }

        val top = popularSongs.take(5)
        if (top.isNotEmpty()) {
            // One section, so its heading stays on screen while focus goes down its songs.
            item("popular") {
                Column(Modifier.wholeSection()) {
                    SectionTitle("Popular", Modifier.padding(horizontal = ScreenPadding))
                    top.forEachIndexed { index, track ->
                        androidx.compose.runtime.key(track.key) {
                            Box(Modifier.padding(start = ScreenPadding - 14.dp, end = ScreenPadding)) {
                                TrackRow(
                                    track,
                                    onClick = { actions.play(top, index) },
                                    onLongClick = { actions.trackMenu(track, top, index) },
                                    showAlbum = true,
                                    focusKey = "artist:popular:$index",
                                )
                            }
                        }
                    }
                }
            }
        }

        for (kind in ReleaseKind.entries) {
            val list = catalogue[kind] ?: continue
            item("catalogue:$kind") { ReleaseShelf(kind.plural, list, name, mbid) }
        }

        val albumIds = albums.mapTo(HashSet()) { it.id }
        val ownedAppearances = appearances?.data.orEmpty().filter { it.libraryAlbumId !in albumIds }
        if (ownedAppearances.isNotEmpty()) {
            item("appearances") {
                Shelf("Appears on in your Library", Modifier.wholeSection()) {
                    itemsIndexed(ownedAppearances, key = { _, track -> track.key }) { index, track ->
                        MediaCard(
                            title = track.title,
                            subtitle = listOfNotNull(track.artist, track.album).joinToString(" · "),
                            artwork = track.artworkUrl,
                            placeholder = Icons.Note,
                            onClick = { actions.play(ownedAppearances, index) },
                            onLongClick = { actions.trackMenu(track, ownedAppearances, index) },
                            focusKey = "artist:appearance:${track.key}",
                        )
                    }
                }
            }
        }
        val others = appearsOn?.data?.releases.orEmpty().filter { it.id !in groupsById && it.id !in hidden }
        if (others.isNotEmpty()) {
            item("appears-on") { ReleaseShelf("Appears on", others, name, mbid, byOthers = true, canHide = appearsOn?.data?.notOwned.orEmpty()) }
        }

        val similarArtists = similar?.data.orEmpty()
        if (similarArtists.isNotEmpty()) {
            item("similar") {
                Shelf("Fans also like", Modifier.wholeSection()) {
                    items(similarArtists, key = { it.id }) {
                        CatalogArtistCard(it.id, it.name, it.image, subtitle = null, focusKey = "artist:similar:${it.id}")
                    }
                }
            }
        }
        if (details?.loading == true && details.data == null) item("loading") { Loading(Modifier.padding(24.dp), "Looking up the discography…") }
    } }
}

/** [canHide] are the releases that can be taken off the page; null for all of them. */
@Composable
private fun ReleaseShelf(title: String, releases: List<ReleaseGroup>, artistName: String, artistMbid: String?, byOthers: Boolean = false, canHide: Set<String>? = null) {
    val nav = LocalNavigator.current
    val actions = rememberActions()
    Shelf(title, Modifier.wholeSection()) {
        items(releases, key = { it.id }) { release ->
            val credit = release.credits.firstOrNull().takeIf { byOthers }
            val by = if (byOthers) credit?.name.orEmpty() else artistName
            val open = {
                nav.push(Route.Album(releaseGroupMbid = release.id, title = release.title, artist = by, artistMbid = if (byOthers) credit?.artist?.id else artistMbid))
            }
            MediaCard(
                title = release.title,
                subtitle = (if (byOthers) listOfNotNull(by.ifBlank { null }, release.year) else listOfNotNull(release.year, release.secondaryTypes.firstOrNull() ?: release.primaryType))
                    .joinToString(" · "),
                artwork = releaseGroupCoverPath(release.id, by, release.title),
                onClick = open,
                onLongClick = if (artistMbid == null || canHide != null && release.id !in canHide) null
                else {
                    { actions.releaseMenu(HiddenRelease(artistMbid, artistName, release.id, release.title), if (byOthers) "$artistName isn't on this" else "Not by this artist", open) }
                },
                focusKey = "artist:release:${release.id}",
            )
        }
    }
}

/** The shelves an artist's releases are sorted into, in page order. */
private enum class ReleaseKind(val plural: String) { Album("Albums"), SingleOrEP("Singles and EPs"), Other("Live, compilations and more") }

private val ReleaseGroup.kind: ReleaseKind
    get() = when {
        primaryType.equals("Compilation", true) || secondaryTypes.isNotEmpty() -> ReleaseKind.Other
        primaryType.equals("Album", true) -> ReleaseKind.Album
        primaryType.equals("EP", true) || primaryType.equals("Single", true) -> ReleaseKind.SingleOrEP
        else -> ReleaseKind.Other
    }

/** A guess for a Library album the discography doesn't list. */
private fun kindByLength(trackCount: Int) = when (trackCount) {
    in 1..6 -> ReleaseKind.SingleOrEP
    else -> ReleaseKind.Album
}

/** Titles compared without case, punctuation or spacing, so "miss me when you’re drunk" finds "Miss Me When You're Drunk". */
private fun titleKey(title: String) = title.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { title.lowercase() }

private fun albumCount(count: Int) = if (count == 1) "1 release" else "$count releases"

/**
 * The artist's photo stretched across the top of the page behind the header,
 * dimmed so the text stays readable, and fading into the page before the
 * songs start. Android 11 and older can't blur, so it is dimmed instead.
 */
@Composable
private fun ArtistBanner(artwork: String?, modifier: Modifier = Modifier) {
    val api = LocalApi.current
    val url = remember(artwork) { artworkUrl(api, artwork, 1280) } ?: return
    // The photo itself is faded, rather than covered in the page's color, so it melts into any background.
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // Nearly gone at the screen's edge, under the menu icons, clearer from behind the
                // photo and title on, and almost whole on the right.
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 0.08f),
                        0.1f to Color.Black.copy(alpha = 0.28f),
                        0.5f to Color.Black.copy(alpha = 0.65f),
                        1f to Color.Black.copy(alpha = 0.9f),
                    ),
                    blendMode = BlendMode.DstIn,
                )
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.85f),
                        0.55f to Color.Black.copy(alpha = 0.55f),
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(0f, -0.4f),
            modifier = Modifier.fillMaxSize().alpha(0.5f),
        )
    }
}

/** Widens a screen to the left by the side menu's strip, so it can draw under it. */
private fun Modifier.underRail(): Modifier = layout { measurable, constraints ->
    val rail = RailWidth.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + rail, maxWidth = constraints.maxWidth + rail))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-rail, 0) }
}
