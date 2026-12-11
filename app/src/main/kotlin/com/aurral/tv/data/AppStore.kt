package com.aurral.tv.data

import android.content.SharedPreferences
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the app keeps between launches: the session (in the app's private
 * storage, which other apps can't read and backups leave out) and a few
 * settings. The password is never stored; Aurral renews a session while it's
 * used, so a TV that plays music now and then stays signed in.
 */
class AppStore(private val prefs: SharedPreferences) {
    private val _session = MutableStateFlow(readSession())
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _autoplay = MutableStateFlow(prefs.getBoolean(KEY_AUTOPLAY, true))
    /** Keep playing similar music from the Library when the queue runs out. */
    val autoplay: StateFlow<Boolean> = _autoplay.asStateFlow()

    /** The last server address typed, offered again after signing out. */
    var lastAddress: String
        get() = prefs.getString(KEY_ADDRESS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ADDRESS, value).apply()

    private fun readSession(): Session? = prefs.getString(KEY_SESSION, null)?.let {
        runCatching { AurralJson.decodeFromString(Session.serializer(), it) }.getOrNull()
    }

    fun saveSession(session: Session?) {
        prefs.edit().apply {
            if (session == null) remove(KEY_SESSION)
            else putString(KEY_SESSION, AurralJson.encodeToString(Session.serializer(), session))
        }.apply()
        _session.value = session
    }

    fun setAutoplay(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOPLAY, enabled).apply()
        _autoplay.value = enabled
    }

    private companion object {
        const val KEY_SESSION = "session"
        const val KEY_AUTOPLAY = "autoplay"
        const val KEY_ADDRESS = "lastAddress"
    }
}
