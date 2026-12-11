package com.aurral.tv.data

import android.content.SharedPreferences
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** Settings that belong to this TV rather than to the Aurral account. */
@Serializable
data class PlaybackSettings(
    /** Keep playing similar music from the Library when the queue runs out. */
    val autoplay: Boolean = true,
    /** `mp3`, `aac` or `opus` to have Aurral convert streams; null plays the original file. */
    val streamFormat: String? = null,
    val streamKbps: Int = 256,
    /** Turn tracks louder than Aurral's target down to it. */
    val levelLoudTracks: Boolean = true,
    /** Turn quiet tracks up toward the target, by at most 6 dB. */
    val turnUpQuietTracks: Boolean = false,
    /** Keep the TV from dimming or starting its screensaver while lyrics show. */
    val keepScreenOnWithLyrics: Boolean = true,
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

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<PlaybackSettings> = _settings.asStateFlow()

    /** The last server address typed, offered again after signing out. */
    var lastAddress: String
        get() = prefs.getString(KEY_ADDRESS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ADDRESS, value).apply()

    private fun readSession(): Session? = prefs.getString(KEY_SESSION, null)?.let {
        runCatching { AurralJson.decodeFromString(Session.serializer(), it) }.getOrNull()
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
    }
}
