@file:Suppress("PropertyName")

package com.aurral.tv.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The shapes below declare only the fields the TV app reads. Aurral sends more.
// They follow Aurral's app contract (docs/src/content/docs/api/app-contract.mdx
// upstream) and the responses of Aurral 3.x.

// ---------------------------------------------------------------- auth

@Serializable
data class ApiContract(
    val version: Int = 0,
    val features: List<String> = emptyList(),
)

@Serializable
data class Permissions(
    val addAlbum: Boolean = false,
    val changeMonitoring: Boolean = false,
    val accessSettings: Boolean = false,
    val accessPlaylists: Boolean = false,
    val deleteAlbum: Boolean = false,
    val deleteTrack: Boolean = false,
)

@Serializable
data class User(
    val id: Long = 0,
    val username: String = "",
    val role: String = "user",
    val permissions: Permissions = Permissions(),
) {
    val isAdmin: Boolean get() = role == "admin"
    val canRequest: Boolean get() = isAdmin || permissions.addAlbum
    val canChangeMonitoring: Boolean get() = isAdmin || permissions.changeMonitoring
    val canOpenPlaylists: Boolean get() = isAdmin || permissions.accessPlaylists
    val canDeleteAlbums: Boolean get() = isAdmin || permissions.deleteAlbum
    /** Aurral takes either permission for a song. */
    val canDeleteSongs: Boolean get() = canDeleteAlbums || permissions.deleteTrack
}

/** Body of `GET /api/health/bootstrap`, the contract's public entry point. */
@Serializable
data class Bootstrap(
    val status: String = "",
    val appVersion: String? = null,
    val authRequired: Boolean = true,
    val onboardingRequired: Boolean = false,
    val oidcOnly: Boolean = false,
    val api: ApiContract? = null,
    /** Present when the request carried a live session, or LAN auto-login applies. */
    val user: User? = null,
) {
    fun hasFeature(name: String): Boolean = api?.features?.contains(name) == true
}

@Serializable
data class LoginResponse(
    val token: String,
    val expiresAt: Long = 0,
    val user: User,
)

@Serializable
data class MeResponse(val user: User, val expiresAt: Long? = null)

// ---------------------------------------------------------------- library

@Serializable
data class LibArtist(
    @Serializable(FlexibleIdSerializer::class) val id: String,
    val identityKey: String? = null,
    val mbid: String? = null,
    val name: String? = null,
    val sortName: String? = null,
    val albumCount: Int = 0,
    val trackCount: Int = 0,
    val available: Boolean = true,
    val userFavorite: Boolean = false,
    /** Server-relative, `/api/library/artists/:id/cover?v=…`. 404 when there is no art. */
    val coverUrl: String? = null,
) {
    val displayName: String get() = name ?: sortName ?: "Unknown artist"
}

@Serializable
data class LibAlbum(
    @Serializable(FlexibleIdSerializer::class) val id: String,
    val identityKey: String? = null,
    /** The release. */
    val mbid: String? = null,
    val releaseGroupMbid: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val artistId: String? = null,
    val title: String? = null,
    val albumArtist: String? = null,
    val releaseDate: String? = null,
    val trackCount: Int = 0,
    val available: Boolean = true,
    val monitored: Boolean = false,
    val userFavorite: Boolean = false,
    val coverUrl: String? = null,
    /** Whether Aurral looks after the album's files, and so can delete them. Null when it doesn't say. */
    val managed: Boolean? = null,
) {
    val displayTitle: String get() = title ?: "Unknown album"
    val year: String? get() = releaseDate?.take(4)?.takeIf { it.isNotBlank() }
}

@Serializable
data class TrackAlbumRef(
    @Serializable(FlexibleIdSerializer::class) val albumId: String,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
)

@Serializable
data class MediaQuality(
    val format: String? = null,
    val bitrate: Double? = null,
    val sampleRate: Double? = null,
    val bitsPerSample: Double? = null,
)

@Serializable
data class TrackFile(
    @Serializable(FlexibleIdSerializer::class) val id: String,
    @Serializable(NullableFlexibleIdSerializer::class) val albumId: String? = null,
    val format: String? = null,
    val durationMs: Double? = null,
    val quality: MediaQuality? = null,
    val available: Boolean = false,
    /** Where the file is on the server. */
    val path: String? = null,
    /** In bytes. */
    val size: Double? = null,
)

@Serializable
data class LibTrack(
    @Serializable(FlexibleIdSerializer::class) val id: String,
    val identityKey: String? = null,
    val mbid: String? = null,
    val title: String? = null,
    val artistName: String? = null,
    val artistMbid: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryArtistId: String? = null,
    val albums: List<TrackAlbumRef> = emptyList(),
    val files: List<TrackFile> = emptyList(),
    val available: Boolean = false,
    val userFavorite: Boolean = false,
    /** Where its files are: `aurral` for its own folder, `readonly` for one it only reads. */
    val sources: List<String> = emptyList(),
)

@Serializable
data class Genre(
    val name: String,
    val artists: Int = 0,
    val albums: Int = 0,
    val tracks: Int = 0,
)

/** One page of `GET /api/library`. */
@Serializable
data class LibraryPage(
    val kind: String = "",
    val page: Int = 1,
    val pageSize: Int = 0,
    val total: Int = 0,
    val hasMore: Boolean = false,
    val artists: List<LibArtist> = emptyList(),
    val albums: List<LibAlbum> = emptyList(),
    val tracks: List<LibTrack> = emptyList(),
    val genres: List<Genre> = emptyList(),
)

/**
 * A Library track ready for the play queue, in the shape radio, an artist's
 * queue, the saved play queue and Browse playlists' `owned` return.
 */
@Serializable
data class QueueTrack(
    @Serializable(FlexibleIdSerializer::class) val id: String,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val streamPath: String? = null,
    val streamFormat: String? = null,
    val durationMs: Long? = null,
    val artistMbid: String? = null,
    val albumMbid: String? = null,
    val trackMbid: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryTrackId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryAlbumId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryArtistId: String? = null,
    val artworkUrl: String? = null,
)

@Serializable
data class QueueTracksResponse(
    val tracks: List<QueueTrack> = emptyList(),
    val hasMore: Boolean = false,
    /** Radio's songs from outside the Library, when asked for. */
    val newSongs: List<QueueTrack> = emptyList(),
)

/** One of `GET /api/library/recent`: the artists with the newest files. */
@Serializable
data class RecentArtist(
    @Serializable(FlexibleIdSerializer::class) val id: String,
    val mbid: String? = null,
    val artistName: String = "",
    val coverUrl: String? = null,
)

@Serializable
data class ArtistLookup(
    val exists: Boolean = false,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryArtistId: String? = null,
    val appearsOnTracks: List<QueueTrack> = emptyList(),
)

/** One value of `POST /api/library/albums/lookup/batch`. Absent means not in the Library. */
@Serializable
data class AlbumLookup(
    val inLibrary: Boolean = false,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryAlbumId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryArtistId: String? = null,
    val status: String = "",
    val monitored: Boolean = false,
    val trackCount: Int = 0,
)

@Serializable
data class RequestAlbumResponse(
    val success: Boolean = false,
    val status: String = "",
    val queued: Boolean = false,
)

@Serializable
data class TrackRequestResponse(
    val success: Boolean = false,
    val alreadyOwned: Boolean = false,
    val queued: Boolean = false,
)

/** A favorite the Library doesn't have. Only songs are read, so the rest of it is left out. */
@Serializable
data class SavedFavorite(
    val kind: String = "",
    val id: String = "",
    val name: String = "",
    val artistName: String = "",
    val artistId: String? = null,
    val albumName: String? = null,
    val albumId: String? = null,
    val durationMs: Long? = null,
)

/** `GET /api/discover/favorites`: what is starred without being in the Library, as `song:recording:<MBID>`. */
@Serializable
internal data class SavedKeys(val keys: List<String> = emptyList())

/** `GET /api/library/favorites/page`: an entry is of the Library, or has the [SavedFavorite] itself. */
@Serializable
internal data class FavoritesPage(val entries: List<Entry> = emptyList(), val total: Int = 0, val trackTotal: Int = 0) {
    @Serializable
    data class Entry(val kind: String = "", val item: SavedFavorite? = null)
}

@Serializable
data class FavoritesWire(
    val artistIds: List<String> = emptyList(),
    val albumIds: List<String> = emptyList(),
    val songIds: List<String> = emptyList(),
)

// ---------------------------------------------------------------- metadata

@Serializable
data class ReleaseGroup(
    val id: String,
    val title: String = "",
    @SerialName("primary-type") val primaryType: String? = null,
    @SerialName("secondary-types") val secondaryTypes: List<String> = emptyList(),
    @SerialName("first-release-date") val firstReleaseDate: String? = null,
    @SerialName("artist-credit") val credits: List<ReleaseCredit> = emptyList(),
) {
    val year: String? get() = firstReleaseDate?.take(4)?.takeIf { it.isNotBlank() }
}

/** Whose release it is. */
@Serializable
data class ReleaseCredit(val name: String = "", val artist: CreditedArtist? = null)

@Serializable
data class CreditedArtist(val id: String? = null)

/** Body of `POST /api/artists/:mbid/appears-on`. */
@Serializable
data class AppearsOnResponse(val items: List<ReleaseGroup> = emptyList())

@Serializable
data class ArtistDetails(
    val id: String = "",
    val name: String = "",
    val disambiguation: String? = null,
    val genres: List<String> = emptyList(),
    val bio: String? = null,
    val overview: String? = null,
    @SerialName("release-groups") val releaseGroups: List<ReleaseGroup> = emptyList(),
)

@Serializable
data class PreviewTrack(
    val id: String,
    val title: String = "",
    val album: String? = null,
    val artworkUrl: String? = null,
    @SerialName("preview_url") val previewUrl: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    val trackMbid: String? = null,
    val albumMbid: String? = null,
)

@Serializable
data class PreviewTracksResponse(val tracks: List<PreviewTrack> = emptyList())

@Serializable
data class SimilarArtist(
    val id: String,
    val name: String = "",
    val image: String? = null,
    val match: Double = 0.0,
)

@Serializable
data class SimilarArtistsResponse(val artists: List<SimilarArtist> = emptyList())

@Serializable
data class ArtistCredit(val name: String = "", val artist: CreditArtist? = null)

@Serializable
data class CreditArtist(val id: String? = null, val name: String? = null)

@Serializable
data class ReleaseGroupDetails(
    val id: String = "",
    val title: String = "",
    @SerialName("primary-type") val primaryType: String? = null,
    @SerialName("first-release-date") val firstReleaseDate: String? = null,
    @SerialName("artist-credit") val artistCredit: List<ArtistCredit> = emptyList(),
    val coverUrl: String? = null,
    val overview: String? = null,
) {
    val artistName: String get() = artistCredit.joinToString("") { it.name }
    val artistMbid: String? get() = artistCredit.firstOrNull()?.artist?.id
}

@Serializable
data class ReleaseGroupTrack(
    val id: String,
    val title: String = "",
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val length: Long? = null,
    val popular: Boolean = false,
    @SerialName("preview_url") val previewUrl: String? = null,
)

// ---------------------------------------------------------------- discover

@Serializable
data class DiscoverArtist(
    val id: String? = null,
    val name: String = "",
    val image: String? = null,
    val imageUrl: String? = null,
    val tags: List<String> = emptyList(),
    val sourceArtist: String? = null,
)

@Serializable
data class Discovery(
    val recommendations: List<DiscoverArtist> = emptyList(),
    val globalTop: List<DiscoverArtist> = emptyList(),
)

@Serializable
data class BrowsePlaylistSummary(
    /** `deezer`, `mix`, `discovery` or `community`. */
    val provider: String = "deezer",
    val id: String,
    val name: String = "",
    val description: String? = null,
    val trackCount: Int = 0,
    val artworkUrl: String? = null,
    val curator: String? = null,
)

@Serializable
data class MadeForYou(
    val discovery: List<BrowsePlaylistSummary> = emptyList(),
    val mixes: List<BrowsePlaylistSummary> = emptyList(),
) {
    val all: List<BrowsePlaylistSummary> get() = discovery + mixes
}

@Serializable
data class BrowseCategory(
    val id: String = "",
    val name: String = "",
    val group: String = "",
    val playlists: List<BrowsePlaylistSummary> = emptyList(),
    /** How many there are in all, when [playlists] is only the first of them. */
    val total: Int = 0,
)

@Serializable
data class BrowseShelf(
    val forYou: List<BrowsePlaylistSummary> = emptyList(),
    val categories: List<BrowseCategory> = emptyList(),
)

/** A mood, genre or decade with a page of its own, which [id] opens. */
@Serializable
data class ExploreTopic(val id: String, val name: String = "", val image: String? = null)

/**
 * A page of Aurral's own catalogue: its first, or that of a topic. Each lists every mood
 * and decade, and in [genres] those close to it. [scenes] and [labels] are only examples,
 * for their pictures: each of the two has one page.
 */
@Serializable
data class ExplorePage(
    val name: String = "",
    val sections: List<BrowseCategory> = emptyList(),
    val genres: List<ExploreTopic> = emptyList(),
    val moods: List<ExploreTopic> = emptyList(),
    val scenes: List<ExploreTopic> = emptyList(),
    val labels: List<ExploreTopic> = emptyList(),
    val decades: List<ExploreTopic> = emptyList(),
)

@Serializable
data class BrowseTrack(
    val artistName: String = "",
    val trackName: String = "",
    val albumName: String? = null,
    val artistMbid: String? = null,
    val albumMbid: String? = null,
    val trackMbid: String? = null,
    val durationMs: Long? = null,
    @SerialName("preview_url") val previewUrl: String? = null,
    val artworkUrl: String? = null,
    /** Set when the Library has the song. */
    val owned: QueueTrack? = null,
)

@Serializable
data class BrowsePlaylist(
    val provider: String = "",
    val id: String = "",
    val name: String = "",
    val description: String? = null,
    val curator: String? = null,
    val artworkUrl: String? = null,
    val tracks: List<BrowseTrack> = emptyList(),
    val libraryPlaylistId: String? = null,
)

@Serializable
data class BrowseSaveResponse(
    val playlistId: String = "",
    val name: String = "",
    val alreadyAdded: Boolean = false,
)

// ---------------------------------------------------------------- playlists

@Serializable
data class PlaylistStats(
    val total: Int = 0,
    val pending: Int = 0,
    val downloading: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
)

@Serializable
data class Flow(
    val id: String,
    val name: String = "",
    val enabled: Boolean = false,
    val size: Int = 0,
    val recordHistory: Boolean = true,
    val artworkRevision: Long? = null,
)

@Serializable
data class StaticPlaylist(
    val id: String,
    val name: String = "",
    val trackCount: Int = 0,
    val recordHistory: Boolean = true,
    val sourceFlowId: String? = null,
    val ownerUsername: String? = null,
    val ownerUserId: Long? = null,
    val importSource: ImportSource? = null,
    val artworkRevision: Long? = null,
) {
    /** Kept the same as a playlist elsewhere, such as on Spotify, so its songs can't be changed. */
    val isSynced: Boolean get() = importSource?.syncEnabled == true

    /** Whether [user] may rename or delete it. Someone it is shared with may only change its songs. */
    fun isManagedBy(user: User?): Boolean = user == null || user.isAdmin || user.id == ownerUserId
}

/** Where an imported playlist came from. */
@Serializable
data class ImportSource(val provider: String? = null, val syncEnabled: Boolean = false)

/** What the server says to a change it has queued. */
@Serializable
data class PlaylistEdit(val playlistId: String = "")

@Serializable
data class PlaylistsStatus(
    val flows: List<Flow> = emptyList(),
    val staticPlaylists: List<StaticPlaylist> = emptyList(),
    val flowStats: Map<String, PlaylistStats> = emptyMap(),
)

/** One track of a flow or playlist, from `GET /api/playlists/jobs/:playlistId`. */
@Serializable
data class PlaylistJob(
    val id: String,
    val artistName: String = "",
    val trackName: String = "",
    val albumName: String? = null,
    val artistMbid: String? = null,
    val albumMbid: String? = null,
    val trackMbid: String? = null,
    /** pending, downloading, done, failed, saved, blocked, cancelled… */
    val status: String = "",
    val durationMs: Long? = null,
    val streamFormat: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryTrackId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryAlbumId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryArtistId: String? = null,
    val artworkUrl: String? = null,
    val favoriteId: String? = null,
    /** When it was put in the playlist, in Unix milliseconds. Null when Aurral doesn't know, and in a flow. */
    val addedAt: Long? = null,
)

/**
 * By when each was added, those with no date last. Songs added together keep the
 * playlist's order, which newest first turns around, as in Aurral's web app.
 */
fun List<PlaylistJob>.byAdded(newestFirst: Boolean): List<PlaylistJob> {
    val (dated, undated) = partition { it.addedAt != null }
    val oldestFirst = dated.sortedBy { it.addedAt }
    return (if (newestFirst) oldestFirst.asReversed() else oldestFirst) + undated
}

// ---------------------------------------------------------------- search

@Serializable
data class LibrarySearchArtist(
    val id: String,
    @Serializable(FlexibleIdSerializer::class) val libraryId: String = "",
    val hasMbid: Boolean = false,
    val name: String = "",
    val image: String? = null,
)

@Serializable
data class LibrarySearchAlbum(
    val id: String? = null,
    @Serializable(FlexibleIdSerializer::class) val libraryId: String = "",
    val title: String = "",
    val artistName: String = "",
    val artistMbid: String? = null,
    val releaseDate: String? = null,
    val coverUrl: String? = null,
)

@Serializable
data class LibrarySearchTrack(
    @Serializable(FlexibleIdSerializer::class) val id: String,
    val title: String = "",
    val artistName: String = "",
    val albumTitle: String? = null,
    val albumMbid: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryAlbumId: String? = null,
    @Serializable(NullableFlexibleIdSerializer::class) val libraryArtistId: String? = null,
    val trackMbid: String? = null,
    val artistMbid: String? = null,
    val durationMs: Long? = null,
    val streamPath: String? = null,
    val coverUrl: String? = null,
)

@Serializable
data class LibrarySearchPlaylist(
    val id: String,
    val name: String = "",
    val trackCount: Int? = null,
    val sourceFlowId: String? = null,
)

@Serializable
data class LibrarySearch(
    val query: String = "",
    val artists: List<LibrarySearchArtist> = emptyList(),
    val albums: List<LibrarySearchAlbum> = emptyList(),
    val tracks: List<LibrarySearchTrack> = emptyList(),
    val playlists: List<LibrarySearchPlaylist> = emptyList(),
)

@Serializable
data class CatalogArtist(
    val id: String,
    val name: String = "",
    val image: String? = null,
    val disambiguation: String? = null,
    val inLibrary: Boolean = false,
)

@Serializable
data class CatalogAlbum(
    val id: String? = null,
    val title: String = "",
    val artistName: String = "",
    val artistMbid: String? = null,
    val releaseDate: String? = null,
    val primaryType: String? = null,
    val coverUrl: String? = null,
    val inLibrary: Boolean = false,
)

@Serializable
data class CatalogTrack(
    val id: String,
    val title: String = "",
    val artistName: String = "",
    val albumTitle: String? = null,
    val albumMbid: String? = null,
    val artistMbid: String? = null,
    val coverUrl: String? = null,
    val inLibrary: Boolean = false,
)

/** Body of `GET /api/search/unified`. `status` is "unavailable" when the metadata server is down. */
@Serializable
data class CatalogSearch(
    val status: String = "ok",
    val artists: List<CatalogArtist> = emptyList(),
    val albums: List<CatalogAlbum> = emptyList(),
    val tracks: List<CatalogTrack> = emptyList(),
)

// ---------------------------------------------------------------- player

@Serializable
data class LyricLine(val start: Long? = null, val value: String = "")

@Serializable
data class Lyrics(val synced: Boolean = false, val lines: List<LyricLine> = emptyList())

@Serializable
data class LyricsResponse(val lyrics: Lyrics? = null)

/** The account's saved play queue, shared with every Aurral client. */
@Serializable
data class PlayQueue(
    val changed: Long = 0,
    val changedBy: String = "",
    val tracks: List<QueueTrack> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0,
)

@Serializable
data class PlayQueueResponse(val queue: PlayQueue? = null)

// ---------------------------------------------------------------- activity

@Serializable
data class ActivityItem(
    val id: String,
    val kind: String? = null,
    val title: String = "",
    val subtitle: String? = null,
    val status: String = "",
    val statusLabel: String? = null,
    val requestedAt: String? = null,
    val progressLabel: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    /** Where the web app links the item, such as `/album/<release-group mbid>`. */
    val href: String? = null,
    /** The download job behind a song row; null on album rows and anything not a download. */
    val jobId: String? = null,
    /** Whether the signed-in user may cancel or retry this download. */
    val canControl: Boolean = false,
    /** A failed song request Aurral keeps retrying daily, which cancelling stops. */
    val canStopWatching: Boolean = false,
    val jobRemoved: Boolean = false,
    val inQueue: Boolean = false,
    val libraryAlbumId: String? = null,
    val albumId: String? = null,
    /** Where an album's songs came from, in words, such as `slskd, Usenet`. */
    val sourceSummary: String? = null,
    /** What fetched an album, such as `slskd`. */
    val actualDownloadSource: String? = null,
    /** What fetched a song, such as `slskd` or `ytdlp`. */
    val downloadSource: String? = null,
    val downloadClient: String? = null,
    /** Who made the request (`aurral`, `lidarr`), or for some rows what fetched it. */
    val source: String? = null,
) {
    /** Where this was downloaded from, as the web app names it, or null when Aurral doesn't say. */
    val sourceLabel: String?
        get() {
            sourceSummary?.takeIf { it.isNotBlank() }?.let { return it }
            val key = listOf(actualDownloadSource, downloadSource, downloadClient)
                .firstOrNull { !it.isNullOrBlank() && it != "unknown" }
                // The requester alone says nothing of where, unless it is a downloader or Lidarr.
                ?: source?.takeIf { it in DOWNLOAD_SOURCES || it == "lidarr" }
                ?: return null
            return DOWNLOAD_SOURCES[key] ?: if (key == "lidarr") "Lidarr" else key
        }
}

/** Aurral's names for its downloaders. */
private val DOWNLOAD_SOURCES = mapOf(
    "slskd" to "slskd",
    "usenet" to "Usenet",
    "nzbget" to "NZBGet",
    "sabnzbd" to "SABnzbd",
    "tidarr" to "Tidarr",
    "deemix" to "deemix",
    "ytdlp" to "yt-dlp",
    "qbittorrent" to "qBittorrent",
    "share" to "Aurral share",
)

@Serializable
data class ActivityPage(
    val view: String = "queue",
    val items: List<ActivityItem> = emptyList(),
    val total: Int = 0,
    val paused: Boolean = false,
    /** Queued downloads the signed-in user may cancel, all at once. */
    val cancelable: Int = 0,
)

// ---------------------------------------------------------------- settings

/** Where Aurral reads a user's listening history from. Null means not set. */
@Serializable
data class ListenHistory(
    /** ListenBrainz username. */
    val listenbrainz: String? = null,
    /** Koito base URL, as the server normalized it. */
    val koito: String? = null,
)

@Serializable
data class ScrobbleConnection(
    val connected: Boolean = false,
    /** The account name on that service, or the Koito host. */
    val displayName: String? = null,
)

@Serializable
data class ScrobbleStatus(
    val listenbrainz: ScrobbleConnection = ScrobbleConnection(),
    val koito: ScrobbleConnection = ScrobbleConnection(),
)

@Serializable
data class ScrobbleLink(val connected: Boolean = false, val displayName: String? = null)

/** One section of the Discover (Home) layout the web app, Pocket and this app share. */
@Serializable
data class DiscoverLayoutEntry(val id: String, val enabled: Boolean = true, val style: String? = null)

@Serializable
data class DiscoverLayoutResponse(val layout: List<DiscoverLayoutEntry>? = null)

@Serializable
data class LibraryScanJob(val queued: Boolean = false, val jobId: Long? = null)

/** Aurral's Discover sections in its default order, as `lib/discoverLayout.ts` lists them. */
val DISCOVER_SECTION_IDS = listOf(
    "recentlyAdded", "madeForYou", "playlists", "recommendedShows", "recentReleases",
    "news", "recommended", "globalTop", "genreSections",
)

/**
 * A stored layout completed the way the server does it: unknown and repeated
 * ids dropped, missing ones appended enabled. Null (never saved) is the default.
 */
fun normalizeDiscoverLayout(layout: List<DiscoverLayoutEntry>?): List<DiscoverLayoutEntry> {
    val seen = mutableSetOf<String>()
    val known = layout.orEmpty().filter { it.id in DISCOVER_SECTION_IDS && seen.add(it.id) }
    return known + DISCOVER_SECTION_IDS.filter { it !in seen }.map { DiscoverLayoutEntry(it, true) }
}
