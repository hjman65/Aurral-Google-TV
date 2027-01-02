package com.aurral.tv.data

import android.content.SharedPreferences
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.isStretchOf
import com.aurral.tv.core.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.util.Locale
import kotlin.random.Random

/** How music plays on this TV for one user. */
@Serializable
data class PlaybackSettings(
    /** Keep playing similar music from the Library when the queue runs out. */
    val autoplay: Boolean = true,
    /** `mp3`, `aac` or `opus` to have Aurral convert streams; null plays the original file. */
    val streamFormat: String? = null,
    val streamKbps: Int = 256,
    /**
     * Turn tracks louder than Aurral's target down to it. Off, so songs play
     * exactly as their files are. It was on until 0.4.0 and saved so for
     * everyone, chosen or not, hence the new name.
     */
    @SerialName("levelLoud") val levelLoudTracks: Boolean = false,
    /** Turn quiet tracks up toward the target, by at most 6 dB. */
    val turnUpQuietTracks: Boolean = false,
    /** Keep the TV from dimming or starting its screensaver while lyrics show. */
    val keepScreenOnWithLyrics: Boolean = true,
    /** Seconds without the remote before Now Playing dims to a drifting cover; 0 for never. */
    val idleAfterSeconds: Int = 30,
    /** How far the idle cover moves about. */
    val idleDrift: IdleDrift = IdleDrift.SMALL,
    /** How bright the idle cover and title are, in percent. */
    val idleBrightness: Int = 60,
    /** Seconds one song fades into the next; 0 for no crossfade. */
    val crossfadeSeconds: Int = 0,
    /** How many songs ahead to keep on the TV, for when the server or network drops; 0 for none. */
    val songsKeptAhead: Int = 3,
    /** One song in how many is new in radio, on a server that can find them; or see NewSongs. */
    val newSongEvery: Int = 5,
)

@Serializable
enum class IdleDrift { OFF, SMALL, MEDIUM, LARGE }

/** What is behind the app's pages. */
@Serializable
enum class AppBackground {
    /** Aurral's near-black, or near-white in light mode. */
    PLAIN,
    /** Black, or white. */
    PURE,
    /** A wash of the primary color. */
    COLOR,
    /** The playing song's cover, blurred. */
    COVER,
}

/** What is behind Now Playing. */
@Serializable
enum class PlayerBackground {
    /** The cover, faded far back but sharp. */
    FADED,
    /** The cover, blurred. */
    COVER,
    COLOR,
    PLAIN,
}

/** How the app looks for one user. Colors are 0xRRGGBB. */
@Serializable
data class Appearance(
    /** Dark text on a light background, rather than light on dark. */
    val light: Boolean = false,
    /** The primary color; null for Aurral's green. */
    val accent: Int? = null,
    /** The last color the user made, kept while they try others. */
    val custom: Int? = null,
    val background: AppBackground = AppBackground.PLAIN,
    val playerBackground: PlayerBackground = PlayerBackground.FADED,
    /**
     * Now Playing's bar ripples while a song plays, rather than lying flat. Saved under a
     * new name since 0.6.3: until then it was on unless turned off, and saved that way for
     * everyone, so what was saved doesn't say who chose it.
     */
    @SerialName("rippleBar")
    val wavyBar: Boolean = false,
)

/** A Library tab's filter and order, kept between launches. */
@Serializable
data class LibraryFilter(
    val favorites: Boolean = false,
    /** monitored, unmonitored or missing; null for any. */
    val status: String? = null,
    val sort: String = "name",
    val direction: String = "asc",
    /** Favorite songs the Library doesn't have, in place of its own. */
    val saved: Boolean = false,
)

/** A release the listener says isn't this artist's, as when the catalogue mixes up two of one name. It doesn't show on their page. */
@Serializable
data class HiddenRelease(val artistMbid: String, val artistName: String, val releaseId: String, val title: String)

/** Everything one user, on one server, has set on this TV. */
@Serializable
private data class UserSettings(
    val playback: PlaybackSettings = PlaybackSettings(),
    val appearance: Appearance = Appearance(),
    val libraryFilters: Map<String, LibraryFilter> = emptyMap(),
    /** What part of the Library the queue this TV saved last came from, if any. */
    val queueSource: LibrarySource? = null,
    /** The keys of that queue's songs, to know it by when another player hands it back. */
    val queueSongs: List<String> = emptyList(),
    val hiddenReleases: List<HiddenRelease> = emptyList(),
)

/**
 * What the app keeps between launches: the session (in the app's private
 * storage, which other apps can't read and backups leave out) and each
 * user's settings. The password is never stored; Aurral renews a session while it's
 * used, so a TV that plays music now and then stays signed in.
 */
class AppStore(private val prefs: SharedPreferences) {
    private val _session = MutableStateFlow(readSession())
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _accounts = MutableStateFlow(readAccounts())
    /** Other users signed in on this TV, kept so Settings can switch back to them without a password. */
    val accounts: StateFlow<List<Session>> = _accounts.asStateFlow()

    /** Each user's settings, by [userKey]. They stay when a user signs out, for when they come back. */
    private var users: Map<String, UserSettings> = readUsers()

    private val _settings = MutableStateFlow(current().playback)
    val settings: StateFlow<PlaybackSettings> = _settings.asStateFlow()

    private val _appearance = MutableStateFlow(current().appearance)
    val appearance: StateFlow<Appearance> = _appearance.asStateFlow()

    private val _hiddenReleases = MutableStateFlow(current().hiddenReleases)
    /** The latest hidden first. */
    val hiddenReleases: StateFlow<List<HiddenRelease>> = _hiddenReleases.asStateFlow()

    fun hideRelease(release: HiddenRelease) = saveHidden(listOf(release) + _hiddenReleases.value.filterNot { it.isSame(release) })

    fun showRelease(release: HiddenRelease) = saveHidden(_hiddenReleases.value.filterNot { it.isSame(release) })

    private fun HiddenRelease.isSame(other: HiddenRelease) = artistMbid == other.artistMbid && releaseId == other.releaseId

    private fun saveHidden(next: List<HiddenRelease>) {
        update { it.copy(hiddenReleases = next) }
        _hiddenReleases.value = next
    }

    fun updateSettings(change: (PlaybackSettings) -> PlaybackSettings) {
        val next = change(_settings.value)
        update { it.copy(playback = next) }
        _settings.value = next
    }

    fun updateAppearance(change: (Appearance) -> Appearance) {
        val next = change(_appearance.value)
        update { it.copy(appearance = next) }
        _appearance.value = next
    }

    /** What part of the Library the user's queue came from when this TV last saved it, for shuffle once it's picked up again. */
    val queueSource: LibrarySource? get() = current().queueSource

    /** Notes that the queue of [songs], by key, came from [source]. */
    fun saveQueueSource(source: LibrarySource?, songs: List<String>) {
        val kept = if (source == null) emptyList() else songs
        val now = current()
        if (source != now.queueSource || kept != now.queueSongs) update { it.copy(queueSource = source, queueSongs = kept) }
    }

    /** What part of the Library [songs] came from, if they are the queue this TV last saved, whoever has had it since. */
    fun queueSourceOf(songs: List<String>): LibrarySource? = current().let { now -> now.queueSource?.takeIf { isStretchOf(songs, now.queueSongs) } }

    /** The filter last picked on a Library [tab] (albums, artists or songs). */
    fun libraryFilter(tab: String): LibraryFilter = current().libraryFilters[tab] ?: LibraryFilter()

    fun saveLibraryFilter(tab: String, filter: LibraryFilter) = update { it.copy(libraryFilters = it.libraryFilters + (tab to filter)) }

    /** The same person on two servers is two users. */
    private fun userKey(session: Session) = "${session.serverUrl}|${session.user?.id}"

    private fun current(): UserSettings = _session.value?.let { users[userKey(it)] } ?: UserSettings()

    private fun update(change: (UserSettings) -> UserSettings) {
        val session = _session.value ?: return
        saveUsers(users + (userKey(session) to change(current())))
    }

    private fun saveUsers(next: Map<String, UserSettings>) {
        users = next
        prefs.edit().putString(KEY_USERS, AurralJson.encodeToString(next)).apply()
    }

    private inline fun <reified T> read(key: String): T? =
        prefs.getString(key, null)?.let { runCatching { AurralJson.decodeFromString<T>(it) }.getOrNull() }

    /**
     * Until 0.6.0 everyone on the TV shared their settings. Each user here
     * keeps what it had, and changes only their own from then on. With nobody
     * here, as after a session ended, they wait for the next to sign in.
     */
    private fun readUsers(): Map<String, UserSettings> {
        if (prefs.contains(KEY_USERS)) return read(KEY_USERS) ?: emptyMap()
        val old = OLD_KEYS.filter(prefs::contains)
        if (old.isEmpty()) return emptyMap()
        val shared = UserSettings(
            // Before there were more settings, only autoplay was kept.
            read(KEY_SETTINGS) ?: PlaybackSettings(autoplay = prefs.getBoolean(KEY_AUTOPLAY, true)),
            read(KEY_APPEARANCE) ?: Appearance(),
            read(KEY_LIBRARY_FILTERS) ?: emptyMap(),
        )
        // A test build kept only the look for each user.
        val looks = read<Map<String, Appearance>>(KEY_LOOKS).orEmpty()
        val here = (listOfNotNull(_session.value) + _accounts.value).map(::userKey)
        val each = here.ifEmpty { listOf(NEXT_USER) }.associateWith { key -> looks[key]?.let { shared.copy(appearance = it) } ?: shared }
        prefs.edit().putString(KEY_USERS, AurralJson.encodeToString(each)).apply { old.forEach(::remove) }.apply()
        return each
    }

    /** The address of the last server used, offered again after signing out. */
    var lastAddress: String
        get() = prefs.getString(KEY_ADDRESS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ADDRESS, value).apply()

    /** Plays the server hasn't taken yet, as [com.aurral.tv.core.PlayOutbox] writes them. */
    var heldPlays: String?
        get() = prefs.getString(KEY_HELD_PLAYS, null)
        set(value) = prefs.edit().putString(KEY_HELD_PLAYS, value).apply()

    /** Four hex digits made once, to tell this TV from another of the same name. */
    val deviceTag: String by lazy {
        prefs.getString(KEY_DEVICE_TAG, null) ?: "%04x".format(Locale.ROOT, Random.nextInt(0x10000)).also {
            prefs.edit().putString(KEY_DEVICE_TAG, it).apply()
        }
    }

    private fun readSession(): Session? = prefs.getString(KEY_SESSION, null)?.let {
        runCatching { AurralJson.decodeFromString(Session.serializer(), it) }.getOrNull()
    }

    private fun readAccounts(): List<Session> = prefs.getString(KEY_ACCOUNTS, null)?.let {
        runCatching { AurralJson.decodeFromString<List<Session>>(it) }.getOrNull()
    } ?: emptyList()

    fun saveAccounts(accounts: List<Session>) {
        prefs.edit().putString(KEY_ACCOUNTS, AurralJson.encodeToString(accounts)).apply()
        _accounts.value = accounts
    }

    /** Takes a user who isn't the one signed in off this TV, with the settings they had here. */
    fun removeAccount(account: Session) {
        saveAccounts(_accounts.value.filterNot { it.isSameUser(account) })
        saveUsers(users - userKey(account))
    }

    fun saveSession(session: Session?) {
        prefs.edit().apply {
            if (session == null) remove(KEY_SESSION)
            else putString(KEY_SESSION, AurralJson.encodeToString(Session.serializer(), session))
        }.apply()
        // Signed out, the sign-in screen keeps the look of whoever was here.
        if (session != null) {
            val waiting = users[NEXT_USER]
            if (waiting != null) saveUsers(users - NEXT_USER + (userKey(session) to (users[userKey(session)] ?: waiting)))
            val theirs = users[userKey(session)] ?: UserSettings()
            _settings.value = theirs.playback
            _appearance.value = theirs.appearance
            _hiddenReleases.value = theirs.hiddenReleases
        }
        _session.value = session
    }

    private companion object {
        const val KEY_SESSION = "session"
        const val KEY_USERS = "users"
        const val KEY_ADDRESS = "lastAddress"
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_DEVICE_TAG = "deviceTag"
        const val KEY_HELD_PLAYS = "heldPlays"

        /** In place of a user's key: settings for whoever signs in next. */
        const val NEXT_USER = ""

        // Where settings were before each user had their own.
        const val KEY_SETTINGS = "settings"
        const val KEY_APPEARANCE = "appearance"
        const val KEY_AUTOPLAY = "autoplay"
        const val KEY_LIBRARY_FILTERS = "libraryFilters"
        const val KEY_LOOKS = "looks"
        val OLD_KEYS = listOf(KEY_SETTINGS, KEY_APPEARANCE, KEY_AUTOPLAY, KEY_LIBRARY_FILTERS, KEY_LOOKS)
    }
}
