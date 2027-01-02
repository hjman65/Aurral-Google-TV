package com.aurral.tv.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.BrowsePlaylistSummary
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibArtist
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.artistImagePath
import com.aurral.tv.core.favoriteEntityId
import com.aurral.tv.core.toTrack
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions

/** A Library album, which opens its page and plays from a long press. */
@Composable
fun AlbumCard(
    album: LibAlbum,
    focusKey: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    width: Dp = 180.dp,
    showArtist: Boolean = true,
    artistMbid: String? = null,
) {
    val nav = LocalNavigator.current
    val actions = rememberActions()
    val api = LocalApi.current
    MediaCard(
        title = album.displayTitle,
        subtitle = if (showArtist) album.albumArtist else album.year,
        artwork = album.coverUrl,
        onClick = { nav.push(Route.Album(albumId = album.id, title = album.displayTitle, artist = album.albumArtist.orEmpty())) },
        onLongClick = {
            actions.collectionMenu(
                album.displayTitle,
                load = { api -> api.albumTracks(album.id).map { it.toTrack(album) } },
                extra = listOfNotNull(
                    MenuItem("Start radio", Icons.Radio) { actions.radio(album.displayTitle, albumIds = listOf(album.id)) },
                    album.identityKey?.let { key ->
                        MenuItem("Add or remove favorite", Icons.FavoriteBorder) { actions.toggleFavorite(favoriteEntityId("album", key), album.displayTitle) }
                    },
                    // Offered when the account may; whether anything is missing is checked when chosen.
                    MenuItem("Download missing songs", Icons.Download) {
                        actions.launch("Couldn't check the album.") {
                            val tracks = api.albumTracks(album.id)
                            val mbid = artistMbid ?: tracks.firstNotNullOfOrNull { it.artistMbid }
                            when {
                                tracks.map { it.toTrack(album) }.all { it.isPlayable } -> actions.toast("Every song on ${album.displayTitle} is already downloaded.")
                                !actions.canDownloadMissing(album, mbid) -> actions.toast("Your account can't download albums.")
                                else -> actions.downloadMissing(album, mbid, album.albumArtist)
                            }
                        }
                    }.takeIf { actions.canRequestAnything() },
                    MenuItem("About", Icons.Info) { actions.aboutAlbum(album) },
                    actions.deleteAlbumItem(album.id, album.displayTitle, album.albumArtist, album.managed),
                ),
            )
        },
        focusKey = focusKey,
        primary = primary,
        width = width,
        modifier = modifier,
    )
}

@Composable
fun LibArtistCard(artist: LibArtist, focusKey: String, modifier: Modifier = Modifier, primary: Boolean = false, width: Dp = 180.dp) {
    val nav = LocalNavigator.current
    val actions = rememberActions()
    MediaCard(
        title = artist.displayName,
        subtitle = when (artist.albumCount) {
            0 -> null
            1 -> "1 album"
            else -> "${artist.albumCount} albums"
        },
        artwork = artist.coverUrl,
        round = true,
        onClick = { nav.push(Route.Artist(libraryId = artist.id, mbid = artist.mbid, name = artist.displayName)) },
        onLongClick = {
            actions.collectionMenu(
                artist.displayName,
                load = { api -> api.artistQueue(artist.mbid ?: artist.id).map { it.toTrack() } },
                extra = listOf(
                    MenuItem("Start radio", Icons.Radio) {
                        actions.radio(artist.displayName, artists = listOf(RadioArtist(artist.id, artist.mbid, artist.displayName)))
                    },
                    MenuItem("About", Icons.Info) { actions.aboutArtist(artist.id, artist.displayName) },
                ),
            )
        },
        focusKey = focusKey,
        primary = primary,
        width = width,
        modifier = modifier,
    )
}

/** An artist known only by MBID, from discovery or search. */
@Composable
fun CatalogArtistCard(mbid: String, name: String, image: String?, subtitle: String?, focusKey: String, modifier: Modifier = Modifier) {
    val nav = LocalNavigator.current
    MediaCard(
        title = name,
        subtitle = subtitle,
        artwork = image ?: artistImagePath(mbid),
        round = true,
        onClick = { nav.push(Route.Artist(mbid = mbid, name = name)) },
        focusKey = focusKey,
        modifier = modifier,
    )
}

@Composable
fun BrowsePlaylistCard(playlist: BrowsePlaylistSummary, focusKey: String, modifier: Modifier = Modifier, primary: Boolean = false, width: Dp = 180.dp) {
    val nav = LocalNavigator.current
    MediaCard(
        title = playlist.name,
        width = width,
        subtitle = playlist.curator ?: "${playlist.trackCount} songs",
        artwork = playlist.artworkUrl,
        placeholder = Icons.Playlists,
        onClick = { nav.push(Route.BrowsePlaylist(playlist.provider, playlist.id, playlist.name, playlist.artworkUrl)) },
        focusKey = focusKey,
        primary = primary,
        modifier = modifier,
    )
}
