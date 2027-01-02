package com.aurral.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.Session
import com.aurral.tv.core.StaticPlaylist
import com.aurral.tv.core.Track
import com.aurral.tv.core.VoiceRequest
import com.aurral.tv.core.findToPlay
import com.aurral.tv.core.formatDuration
import com.aurral.tv.core.savedSongId
import com.aurral.tv.core.starringDownloads
import com.aurral.tv.ui.screens.SAVED_ROW
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.HiddenRelease
import com.aurral.tv.data.friendly
import com.aurral.tv.playback.MediaItems
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.components.FocusMemory
import com.aurral.tv.ui.components.LocalFocusMemory
import com.aurral.tv.ui.components.MenuHost
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.nav.Navigator
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.screens.shuffleLibrary
import com.aurral.tv.ui.screens.startYourRadio
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

val LocalMenu = staticCompositionLocalOf<MenuHost> { error("No menu host") }

/** What any screen can do with music: play it, queue it, star it, open where it came from. */
class Actions(
    private val app: AurralTvApp,
    private val api: AurralApi,
    private val session: Session,
    private val player: PlayerController,
    private val nav: Navigator,
    private val menu: MenuHost,
    private val memory: FocusMemory? = null,
    private val moveFocus: (FocusDirection) -> Boolean = { false },
) {
    val newSongEvery get() = app.newSongEvery

    fun toast(text: String) = app.toaster.show(text)

    /** Runs [block] in the app's scope, so leaving the screen doesn't cancel it, and toasts a failure. */
    fun launch(failure: String, block: suspend () -> Unit) {
        app.scope.launch {
            try {
                block()
            } catch (e: Exception) {
                toast("$failure ${e.friendly()}")
            }
        }
    }

    fun play(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false, source: LibrarySource? = null) {
        if (tracks.none { it.isPlayable }) return toast("Nothing here can play yet.")
        player.play(tracks, start, shuffle, source = source)
    }

    /** Fetches a list, then plays it. */
    fun playLoaded(failure: String = "Couldn't play.", shuffle: Boolean = false, source: LibrarySource? = null, load: suspend (AurralApi) -> List<Track>) =
        launch(failure) {
            val tracks = load(api)
            if (tracks.none { it.isPlayable }) toast("Nothing here can play yet.") else player.play(tracks, shuffle = shuffle, source = source)
        }

    /** Whether radio can start from a playlist or flow. */
    val canPlaylistRadio get() = session.hasFeature("playlistRadio")

    fun radio(
        label: String,
        trackIds: List<String> = emptyList(),
        albumIds: List<String> = emptyList(),
        artists: List<RadioArtist> = emptyList(),
        playlistId: String? = null,
    ) =
        launch("Couldn't start radio.") {
            val tracks = api.radio(trackIds, albumIds, artists, limit = 50, newSongEvery = app.newSongEvery, playlistId = playlistId)
            if (tracks.isEmpty()) toast("There isn't enough in your Library for $label radio yet.")
            else {
                player.play(tracks)
                toast("$label radio")
            }
        }

    /**
     * What starring [track] goes by; null when it can't be, as on a server that only stars the
     * Library's songs, or when that would have Aurral download it, which nobody asked for.
     */
    fun starIdOf(track: Track): String? = when {
        track.favoriteId in app.favorites -> track.favoriteId
        !session.hasFeature("songFavorites") -> track.favoriteId.takeIf { !track.starringDownloads }
        else -> track.savedSongId ?: track.favoriteId.takeIf { !track.starringDownloads }
    }

    fun toggleFavorite(track: Track) {
        val id = starIdOf(track)
        toggleFavorite(id, track.title, track.takeIf { id == it.savedSongId })
    }

    /** [saved] is the song itself when the Library doesn't have it. */
    fun toggleFavorite(id: String?, name: String, saved: Track? = null) {
        if (id == null) return
        launch("Couldn't change favorites.") {
            val row = memory?.key?.takeIf { it.startsWith(SAVED_ROW) }
            val starred = app.favorites.toggle(api, id, saved, leaving = row?.let { { memory.stepAside(it, inPlace = false, moveFocus) } })
            // Lists of favorites are read again the next time they open.
            for (kind in listOf("albums", "artists", "songs")) app.cache.invalidate("${api.serverUrl}|library/$kind/fav/")
            toast(if (starred) "Added $name to favorites" else "Removed $name from favorites")
        }
    }

    fun openAlbum(track: Track) {
        when {
            track.libraryAlbumId != null -> nav.push(Route.Album(albumId = track.libraryAlbumId, title = track.album.orEmpty(), artist = track.artist))
            track.albumMbid != null -> nav.push(Route.Album(releaseGroupMbid = track.albumMbid, title = track.album.orEmpty(), artist = track.artist, artistMbid = track.artistMbid))
            else -> toast("Aurral doesn't know this song's album.")
        }
    }

    fun openArtist(track: Track) {
        if (track.libraryArtistId == null && track.artistMbid == null) return toast("Aurral doesn't know this artist yet.")
        nav.push(Route.Artist(libraryId = track.libraryArtistId, mbid = track.artistMbid, name = track.artist))
    }

    fun requestTrack(track: Track) = launch("Couldn't request it.") {
        val result = api.requestTrack(track)
        toast(
            when {
                result.alreadyOwned -> "${track.title} is already in your Library."
                else -> "Requested ${track.title}. Aurral will download it."
            },
        )
    }

    /**
     * Whether this account can have Aurral fetch an album's missing songs, as Pocket's
     * re-search does: an unmonitored album is monitored, a monitored one requested again.
     */
    fun canDownloadMissing(album: LibAlbum, artistMbid: String?): Boolean {
        val user = session.user ?: return false
        return if (!album.monitored) user.canChangeMonitoring
        else user.canRequest && (album.releaseGroupMbid ?: album.mbid) != null && artistMbid != null
    }

    fun canRequestAnything(): Boolean = session.user?.let { it.canRequest || it.canChangeMonitoring } == true

    fun downloadMissing(album: LibAlbum, artistMbid: String?, artistName: String?) = launch("Couldn't download the missing songs.") {
        val albumMbid = album.releaseGroupMbid ?: album.mbid
        when {
            !album.monitored -> api.monitorAlbum(album.id)
            albumMbid != null && artistMbid != null ->
                api.requestAlbum(albumMbid, album.displayTitle, artistMbid, artistName ?: album.albumArtist.orEmpty())
            else -> return@launch toast("Aurral doesn't know this album well enough to search for it.")
        }
        toast("Aurral will download the rest of ${album.displayTitle}.")
    }

    /** A song's file and how it streams to this TV. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun about(track: Track) {
        val options = MediaItems.options(app)
        val playing = player.current?.key == track.key
        val format = track.format?.takeIf { it.isNotBlank() }?.lowercase()
        val details = buildList {
            add("Artist" to track.artist)
            track.album?.let { add("Album" to it) }
            track.durationMs?.takeIf { it > 0 }?.let { add("Length" to formatDuration(it)) }
            addAll(fileDetails(track))
            add(
                "Streams as" to when {
                    track.streamPath != null ->
                        MediaItems.qualityLabel(track, options, flacCopy = playing && player.currentUsesFlacCopy())
                            ?.let { if (options.format == null && !(playing && player.currentUsesFlacCopy()) && format !in NEEDS_CONVERTING) "$it (the original file)" else it }
                            ?: "The original file"
                    track.previewUrl == null -> "Not downloaded yet"
                    playing && player.playsWholePreview -> "The whole song, which your server found online"
                    !playing && options.wholePreviews -> "The whole song if your server finds it online, or else a 30-second preview"
                    else -> "A 30-second preview"
                },
            )
            add(
                "Stream setting" to (options.format?.let { "${it.uppercase()} at ${options.kbps} kbps" } ?: "Original quality"),
            )
            if (playing) {
                player.currentAudioFormat()?.let { decoded ->
                    val parts = listOfNotNull(
                        decoded.sampleMimeType?.substringAfter('/')?.removePrefix("x-")?.uppercase()?.takeIf { it.isNotBlank() },
                        decoded.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
                        decoded.sampleRate.takeIf { it > 0 }?.let(::khz),
                        when (decoded.channelCount) {
                            1 -> "mono"
                            2 -> "stereo"
                            in 3..Int.MAX_VALUE -> "${decoded.channelCount} channels"
                            else -> null
                        },
                    )
                    if (parts.isNotEmpty()) add("Playing now" to parts.joinToString(" · "))
                }
                app.audioOutput?.let { add("Sent to Android" to it) }
            }
        }
        menu.show(track.title, listOf(MenuItem("Close", Icons.Close) {}), details)
    }

    /** An album's files, summed up, and how they stream to this TV. Loads the songs when not given. */
    fun aboutAlbum(album: LibAlbum, loaded: List<Track>? = null) = launch("Couldn't read the album.") {
        val tracks = loaded ?: api.albumTracks(album.id).map { it.toTrack(album) }
        val downloaded = tracks.filter { it.streamPath != null }
        val missing = tracks.size - downloaded.size
        val options = MediaItems.options(app)
        val details = buildList {
            album.albumArtist?.let { add("Artist" to it) }
            album.releaseDate?.takeIf { it.isNotBlank() }?.let { add("Released" to it.take(10)) }
            add("Songs" to if (missing > 0) "${tracks.size} (${downloaded.size} downloaded, $missing missing)" else "${tracks.size}")
            // Aurral knows only downloaded songs' lengths.
            tracks.sumOf { it.durationMs ?: 0L }.takeIf { it > 0 }?.let { add((if (missing > 0) "Length downloaded" else "Length") to formatDuration(it)) }
            addFileSummary(downloaded)
            add("Monitored" to if (album.monitored) "Yes, Aurral fetches what's missing" else "No")
            add("Streams as" to (options.format?.let { "${it.uppercase()} at ${options.kbps} kbps (converted by Aurral)" } ?: "The original files"))
        }
        menu.show(album.displayTitle, listOf(MenuItem("Close", Icons.Close) {}), details)
    }

    /** All of an artist's Library music, summed up. Loads what isn't given. */
    fun aboutArtist(artistId: String, name: String, loadedAlbums: List<LibAlbum>? = null) = launch("Couldn't read the artist.") {
        val albums = loadedAlbums ?: api.artistAlbums(artistId).second
        val tracks = api.artistTracks(artistId).map { it.toTrack() }
        val downloaded = tracks.filter { it.streamPath != null }
        val missing = tracks.size - downloaded.size
        val options = MediaItems.options(app)
        val details = buildList {
            if (albums.isNotEmpty()) {
                val monitored = albums.count { it.monitored }
                add("Releases" to "${albums.size} in your Library" + if (monitored > 0) " ($monitored monitored)" else "")
                val years = albums.mapNotNull { it.year }.sorted()
                if (years.isNotEmpty()) add("Years" to if (years.first() == years.last()) years.first() else "${years.first()} to ${years.last()}")
            }
            add("Songs" to if (missing > 0) "${tracks.size} (${downloaded.size} downloaded, $missing missing)" else "${tracks.size}")
            tracks.sumOf { it.durationMs ?: 0L }.takeIf { it > 0 }?.let { add((if (missing > 0) "Length downloaded" else "Length") to formatDuration(it)) }
            addFileSummary(downloaded)
            add("Streams as" to (options.format?.let { "${it.uppercase()} at ${options.kbps} kbps (converted by Aurral)" } ?: "The original files"))
        }
        menu.show(name, listOf(MenuItem("Close", Icons.Close) {}), details)
    }

    /** The long-press menu for a song. [list] and [index] let "Play from here" keep the rest. */
    fun trackMenu(track: Track, list: List<Track> = emptyList(), index: Int = -1, extra: List<MenuItem> = emptyList(), source: LibrarySource? = null) {
        val items = buildList {
            if (track.isPlayable) {
                add(MenuItem("Play next", Icons.PlayNext) { player.playNext(listOf(track)); toast("Plays next: ${track.title}") })
                add(MenuItem("Add to queue", Icons.Queue) { player.enqueue(listOf(track)); toast("Added to queue: ${track.title}") })
            }
            track.libraryTrackId?.let { id ->
                add(MenuItem("Start radio", Icons.Radio) { radio(track.title, trackIds = listOf(id)) })
            }
            starIdOf(track)?.let { id ->
                val starred = id in app.favorites
                add(MenuItem(if (starred) "Remove from favorites" else "Add to favorites", if (starred) Icons.Favorite else Icons.FavoriteBorder) {
                    toggleFavorite(track)
                })
            }
            if (canPutInPlaylist(track)) add(MenuItem("Add to playlist", Icons.Playlists) { addToPlaylist(track.title) { listOf(track) } })
            addAll(extra)
            // Songs not in the Library, and Library songs whose file is missing.
            if (track.streamPath == null && session.user?.canRequest == true) add(MenuItem("Download", Icons.Download) { requestTrack(track) })
            if (track.libraryAlbumId != null || track.albumMbid != null) add(MenuItem("Go to album", Icons.Album) { openAlbum(track) })
            if (track.libraryArtistId != null || track.artistMbid != null) add(MenuItem("Go to artist", Icons.Person) { openArtist(track) })
            if (index >= 0 && list.size > 1) add(MenuItem("Play from here", Icons.Play) { play(list, index, source = source) })
            add(MenuItem("About", Icons.Info) { about(track) })
            if (track.isDeletable && session.user?.canDeleteSongs == true) add(MenuItem("Delete from server", Icons.Delete) { deleteTrack(track) })
        }
        menu.show("${track.title} · ${track.artist}", items)
    }

    /** The long-press menu for a whole collection, given how to load its songs. */
    fun collectionMenu(title: String, load: suspend (AurralApi) -> List<Track>, extra: List<MenuItem> = emptyList(), canAdd: Boolean = true) {
        menu.show(
            title,
            listOfNotNull(
                MenuItem("Play", Icons.Play) { playLoaded(load = load) },
                MenuItem("Shuffle", Icons.Shuffle) { playLoaded(shuffle = true, load = load) },
                MenuItem("Play next", Icons.PlayNext) { launch("Couldn't queue it.") { player.playNext(load(api)); toast("Plays next: $title") } },
                MenuItem("Add to queue", Icons.Queue) { launch("Couldn't queue it.") { player.enqueue(load(api)); toast("Added to queue: $title") } },
                MenuItem("Add to playlist", Icons.Playlists) { addToPlaylist(title, load) }.takeIf { canAdd && canEditPlaylists },
            ) + extra,
        )
    }

    // ------------------------------------------------------------ hiding

    /** The long-press menu for a release on an artist's page that the Library doesn't have. */
    fun releaseMenu(release: HiddenRelease, label: String, open: () -> Unit) = menu.show(
        release.title,
        listOf(
            MenuItem("Open", Icons.Album, open),
            MenuItem(label, Icons.Close) {
                leaving {
                    app.store.hideRelease(release)
                    toast("Hidden from ${release.artistName}'s page. To undo it, go to Settings, then Hidden albums.")
                }
            },
        ),
    )

    fun showRelease(release: HiddenRelease) = leaving {
        app.store.showRelease(release)
        toast("${release.title} is back on ${release.artistName}'s page")
        if (app.store.hiddenReleases.value.isEmpty() && nav.current is Route.SettingsPage) nav.pop()
    }

    /** Runs [change], which takes the item with focus off the screen, once focus has moved to one beside it. */
    private fun leaving(change: () -> Unit) {
        val at = memory?.key
        app.scope.launch {
            if (at != null) {
                // The menu may still be closing.
                withTimeoutOrNull(1_000) { while (!memory.isOn(at)) delay(20) }
                memory.stepAside(at, inPlace = false, moveFocus)
            }
            change()
        }
    }

    // ------------------------------------------------------------ deleting

    /** Asks first, as there is no way back. */
    private fun deleteTrack(track: Track) {
        val id = track.libraryTrackId ?: return
        confirmDelete(track.title, "song", listOf("Song" to "${track.title} · ${track.artist}")) {
            api.deleteTrack(id)
            player.removeSongs { it.libraryTrackId == id }
        }
    }

    /** For an album's long-press menu. Null when this account can't delete it, or Aurral doesn't look after its files. */
    fun deleteAlbumItem(albumId: String, title: String, artist: String?, managed: Boolean? = null): MenuItem? {
        if (managed == false || session.user?.canDeleteAlbums != true) return null
        return MenuItem("Delete from server", Icons.Delete) {
            launch("Couldn't read the album.") {
                val songs = api.albumTracks(albumId)
                val ids = songs.map { it.id }.toSet()
                val about = listOf("Album" to listOfNotNull(title, artist).joinToString(" · "), "Songs" to songs.size.toString())
                confirmDelete(title, "album", about) {
                    api.deleteAlbum(albumId)
                    player.removeSongs { it.playedFromAlbumId == albumId || it.libraryTrackId in ids }
                }
            }
        }
    }

    private fun confirmDelete(title: String, kind: String, about: List<Pair<String, String>>, delete: suspend () -> Unit) {
        val at = memory?.key
        menu.show(
            "Delete this $kind from your server?",
            listOf(
                MenuItem("Keep it", null) {},
                MenuItem("Delete $kind", Icons.Delete) {
                    launch("Couldn't delete $title.") {
                        delete()
                        // Now Playing keeps its buttons whatever is deleted.
                        if (at != null && !at.startsWith("np:")) memory.stepAside(at, inPlace = NUMBERED.any(at::startsWith), moveFocus)
                        toast("Deleted $title")
                        app.libraryDeleted()
                    }
                },
            ),
            about + listOf(
                "Files" to "Deleted for everyone who uses this server. This can't be undone.",
                "Afterwards" to "Aurral won't download it again by itself.",
            ),
        )
    }

    // ------------------------------------------------------------ playlists

    private val canEditPlaylists: Boolean get() = session.user?.canOpenPlaylists != false

    /** A song Aurral has, or that it may be asked to fetch for the playlist. */
    private fun canPutInPlaylist(track: Track) = canEditPlaylists && (track.streamPath != null || session.user?.canRequest != false)

    /** Asks which playlist, or a new one, and puts the songs [load] gives in it. */
    fun addToPlaylist(title: String, load: suspend (AurralApi) -> List<Track>) = launch("Couldn't load your playlists.") {
        val playlists = api.playlists().staticPlaylists.filterNot { it.isSynced }
        menu.show(
            "Add $title to",
            listOf(MenuItem("New playlist", Icons.Add) { newPlaylist(load) }) +
                playlists.map { playlist ->
                    MenuItem(playlist.name, Icons.Playlists) {
                        launch("Couldn't add to ${playlist.name}.") {
                            val tracks = load(api)
                            if (tracks.isEmpty()) return@launch toast("There are no songs to add.")
                            api.addToPlaylist(playlist.id, tracks)
                            toast(if (tracks.size == 1) "Added ${tracks[0].title} to ${playlist.name}" else "Added ${tracks.size} songs to ${playlist.name}")
                            app.playlistsChanged()
                        }
                    }
                },
        )
    }

    /** Asks for a name and makes a playlist, holding the songs [load] gives if there is one. */
    fun newPlaylist(load: (suspend (AurralApi) -> List<Track>)? = null) =
        menu.ask("New playlist", "Playlist name", "Create") { name ->
            launch("Couldn't make the playlist.") {
                val tracks = load?.invoke(api).orEmpty()
                api.createPlaylist(name, tracks)
                toast(if (tracks.isEmpty()) "Made $name" else "Made $name with ${if (tracks.size == 1) "1 song" else "${tracks.size} songs"}")
                app.playlistsChanged()
            }
        }

    fun renamePlaylist(playlist: StaticPlaylist) =
        menu.ask("Rename ${playlist.name}", "Playlist name", "Rename", initial = playlist.name) { name ->
            if (name != playlist.name) launch("Couldn't rename the playlist.") {
                api.renamePlaylist(playlist.id, name)
                toast("Renamed to $name")
                app.playlistsChanged()
            }
        }

    /** Asks first. [onDeleted] runs once the server has agreed, as for leaving the playlist's page. */
    fun deletePlaylist(playlist: StaticPlaylist, onDeleted: () -> Unit = {}) = menu.show(
        "Delete ${playlist.name}? Its songs stay in your Library.",
        listOf(
            MenuItem("Keep it", null) {},
            MenuItem("Delete playlist", Icons.Delete) {
                launch("Couldn't delete the playlist.") {
                    api.deletePlaylist(playlist.id)
                    toast("Deleted ${playlist.name}")
                    app.playlistsChanged()
                    onDeleted()
                }
            },
        ),
    )

    /** The long-press menu for one of the user's playlists. */
    fun playlistMenu(playlist: StaticPlaylist) = collectionMenu(
        playlist.name,
        load = { api -> api.playlistJobs(playlist.id).map { it.toTrack(playlist.recordHistory) } },
        extra = listOfNotNull(
            MenuItem("Start radio", Icons.Radio) { radio(playlist.name, playlistId = playlist.id) }.takeIf { canPlaylistRadio },
        ) + if (!canEditPlaylists || !playlist.isManagedBy(session.user)) emptyList() else listOf(
            MenuItem("Rename", Icons.Edit) { renamePlaylist(playlist) },
            MenuItem("Delete playlist", Icons.Delete) { deletePlaylist(playlist) },
        ),
        canAdd = false,
    )

    // ------------------------------------------------------------ voice

    /** Plays what someone asked for aloud, or searches for it when the Library has nothing like it. */
    fun playSpoken(request: VoiceRequest) = launch("Couldn't play that.") {
        // Asked for from outside, the app may still be starting.
        withTimeoutOrNull(10_000) { snapshotFlow { player.connected }.first { it } }
        if (request.isAnything) {
            if (player.hasQueue && !request.shuffle) {
                if (!player.isPlaying) player.toggle()
            } else {
                if (request.shuffle) shuffleLibrary(this@Actions) else startYourRadio(this@Actions)
            }
            return@launch nav.push(Route.NowPlaying)
        }
        val found = api.findToPlay(request)
        if (found == null) {
            toast("Nothing in your Library matches “${request.spoken}”.")
            app.searchFor.value = request.spoken
            if (nav.current != Route.Search) nav.push(Route.Search)
        } else {
            player.play(found.tracks, shuffle = request.shuffle, source = found.source)
            toast("Playing ${found.label}")
            nav.push(Route.NowPlaying)
        }
    }
}

@Composable
fun rememberActions(): Actions {
    val app = LocalApp.current
    val api = LocalApi.current
    val session = LocalSession.current
    val player = LocalPlayer.current
    val nav = LocalNavigator.current
    val menu = LocalMenu.current
    val memory = LocalFocusMemory.current
    val focus = LocalFocusManager.current
    return remember(app, api, session, player, nav, menu, memory, focus) { Actions(app, api, session, player, nav, menu, memory, focus::moveFocus) }
}

/** What the focus keys of numbered lists start with. */
private val NUMBERED = listOf("albumtrack:", "playlisttrack:", "browsetrack:", "artist:popular:")

/** What is known of a song's file, as label and value rows. */
internal fun fileDetails(track: Track): List<Pair<String, String>> = buildList {
    track.format?.takeIf { it.isNotBlank() }?.lowercase()?.let { format ->
        val kind = when (format) {
            in LOSSLESS -> " (lossless)"
            in LOSSY -> " (lossy)"
            else -> ""
        }
        add("File type" to format.uppercase() + kind)
    }
    track.bitrateKbps?.let { add("Bitrate" to "%,d kbps".format(it)) }
    track.sampleRateHz?.let { add("Sample rate" to khz(it)) }
    track.bitDepth?.let { add("Bit depth" to "$it-bit") }
    track.fileSizeBytes?.let { add("File size" to megabytes(it)) }
    track.fileName?.let { add("File" to it) }
}

private val LOSSLESS = setOf("flac", "alac", "wav", "aif", "aiff", "ape", "wv", "wavpack", "dsf", "dff", "tta")
private val LOSSY = setOf("mp3", "aac", "m4a", "ogg", "opus", "wma", "mpc")
/** Codecs Aurral sends as a FLAC copy, which the stream label already says. */
private val NEEDS_CONVERTING = setOf("alac", "ape", "wv", "wavpack", "dsf", "dff", "tta", "mpc", "wma", "aif", "aiff")

private fun khz(hz: Int): String =
    if (hz % 1000 == 0) "${hz / 1000} kHz" else "%.1f kHz".format(hz / 1000.0)

private fun megabytes(bytes: Long): String =
    if (bytes >= 1_000_000_000) "%.2f GB".format(bytes / 1e9) else "%.1f MB".format(bytes / 1e6)

/** File types, quality, bitrate and size of [downloaded] songs, as album and artist About show them. */
private fun MutableList<Pair<String, String>>.addFileSummary(downloaded: List<Track>) {
    val formats = downloaded.mapNotNull { it.format?.takeIf { f -> f.isNotBlank() }?.lowercase() }.groupingBy { it }.eachCount()
    if (formats.isNotEmpty()) {
        add(
            "File type" to formats.entries.sortedByDescending { it.value }.joinToString(", ") { (format, count) ->
                val kind = when (format) {
                    in LOSSLESS -> " (lossless)"
                    in LOSSY -> " (lossy)"
                    else -> ""
                }
                format.uppercase() + kind + if (formats.size > 1) " × $count" else ""
            },
        )
    }
    val qualities = downloaded.mapNotNull { track ->
        listOfNotNull(track.bitDepth?.let { "$it-bit" }, track.sampleRateHz?.let(::khz)).joinToString(" / ").ifBlank { null }
    }.groupingBy { it }.eachCount()
    if (qualities.isNotEmpty()) {
        add("Quality" to qualities.entries.sortedByDescending { it.value }.joinToString(", ") { (quality, count) ->
            quality + if (qualities.size > 1) " × $count" else ""
        })
    }
    val bitrates = downloaded.mapNotNull { it.bitrateKbps }
    if (bitrates.isNotEmpty()) {
        val low = bitrates.min()
        val high = bitrates.max()
        add("Bitrate" to if (low == high) "%,d kbps".format(low) else "%,d kbps average (%,d to %,d)".format(bitrates.average().toInt(), low, high))
    }
    downloaded.mapNotNull { it.fileSizeBytes }.takeIf { it.isNotEmpty() }?.sum()?.let { add("Size" to megabytes(it)) }
}
