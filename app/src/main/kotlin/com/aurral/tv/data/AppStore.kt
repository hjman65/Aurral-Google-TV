package com.aurral.tv.data

import android.content.SharedPreferences
import com.aurral.tv.core.AurralJson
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

/** Settings that belong to this TV rather than to the Aurral account. */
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
)

/** A Library tab's filter and order, kept between launches. */
@Serializable
data class LibraryFilter(
    val favorites: Boolean = false,
    /** monitored, unmonitored or missing; null for any. */
    val status: String? = null,
    val sort: String = "name",
    val direction: String = "asc",
)

/**
 * What the app keeps between launches: the session (in the app's private
 * storage, which other apps can't read and backups leave out) and the TV's
 * settings. The password is never stored; Aurral renews a session while it's
 * used, so a TV that plays music now and then stays signed in.
 */
class AppStore(private val prefs: SharedPreferences) {
    private val _session = MutableStateFlow(readSession())
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _accounts = MutableStateFlow(readAccounts())
    /** Other users signed in on this TV, kept so Settings can switch back to them without a password. */
    val accounts: StateFlow<List<Session>> = _accounts.asStateFlow()

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<PlaybackSettings> = _settings.asStateFlow()

    private var libraryFilters: Map<String, LibraryFilter> = prefs.getString(KEY_LIBRARY_FILTERS, null)?.let {
        runCatching { AurralJson.decodeFromString<Map<String, LibraryFilter>>(it) }.getOrNull()
    } ?: emptyMap()

    /** The filter last picked on a Library [tab] (albums, artists or songs). */
    fun libraryFilter(tab: String): LibraryFilter = libraryFilters[tab] ?: LibraryFilter()

    fun saveLibraryFilter(tab: String, filter: LibraryFilter) {
        libraryFilters = libraryFilters + (tab to filter)
        prefs.edit().putString(KEY_LIBRARY_FILTERS, AurralJson.encodeToString(libraryFilters)).apply()
    }

    /** The address of the last server used, offered again after signing out. */
    var lastAddress: String
        get() = prefs.getString(KEY_ADDRESS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ADDRESS, value).apply()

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

    private fun readSettings(): PlaybackSettings {
        val stored = prefs.getString(KEY_SETTINGS, null)?.let {
            runCatching { AurralJson.decodeFromString(PlaybackSettings.serializer(), it) }.getOrNull()
        }
        // Before there were more settings, only autoplay was kept.
        return stored ?: PlaybackSettings(autoplay = prefs.getBoolean(KEY_AUTOPLAY, true))
    }

    fun saveSession(session: Session?) {
        prefs.edit().apply {
            if (session == null) remove(KEY_SESSION)
            else putString(KEY_SESSION, AurralJson.encodeToString(Session.serializer(), session))
        }.apply()
        _session.value = session
    }

    fun updateSettings(change: (PlaybackSettings) -> PlaybackSettings) {
        val next = change(_settings.value)
        prefs.edit().putString(KEY_SETTINGS, AurralJson.encodeToString(PlaybackSettings.serializer(), next)).apply()
        _settings.value = next
    }

    private companion object {
        const val KEY_SESSION = "session"
        const val KEY_SETTINGS = "settings"
        const val KEY_AUTOPLAY = "autoplay"
        const val KEY_ADDRESS = "lastAddress"
        const val KEY_LIBRARY_FILTERS = "libraryFilters"
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_DEVICE_TAG = "deviceTag"
    }
}
