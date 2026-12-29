package com.aurral.tv.data

import android.content.SharedPreferences
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** Something that went wrong, for Settings → Recent problems. */
@Serializable
data class Problem(
    /** When it last happened. */
    val at: Long,
    val text: String,
    /** The song's title and artist; null when it isn't about one. */
    val song: String? = null,
    /** How often it happened in a row. */
    val times: Int = 1,
    /** Whose music it was, by [ownerOf], as others on this TV don't see it. */
    val user: Int = 0,
)

/**
 * The last problems with playback, newest first, kept on this TV only. Never
 * put an address, a token or an error's own text in here: people photograph
 * the list for bug reports, and those can hold both.
 */
class ProblemLog(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    private val _all = MutableStateFlow(read())
    val all: StateFlow<List<Problem>> = _all.asStateFlow()

    fun add(text: String, song: String?, user: Int) {
        val last = _all.value.firstOrNull()
        val again = last != null && last.text == text && last.song == song && last.user == user && now() - last.at < SAME_MS
        save(
            if (again) listOf(last.copy(at = now(), times = last.times + 1)) + _all.value.drop(1)
            else (listOf(Problem(now(), text, song, user = user)) + _all.value).take(MOST),
        )
    }

    fun clear(user: Int) = save(_all.value.filterNot { it.user == user })

    private fun save(next: List<Problem>) {
        _all.value = next
        prefs.edit().putString(KEY, AurralJson.encodeToString(next)).apply()
    }

    private fun read(): List<Problem> =
        prefs.getString(KEY, null)?.let { runCatching { AurralJson.decodeFromString<List<Problem>>(it) }.getOrNull() }.orEmpty()

    companion object {
        const val MOST = 50

        /** Tells users apart without naming their server. The same id on another server is somebody else. */
        fun ownerOf(session: Session?): Int = "${session?.serverUrl}|${session?.user?.id}".hashCode()

        private const val KEY = "problems"
        /** The same thing again this soon is one problem, not a new one. */
        private const val SAME_MS = 10 * 60_000L
    }
}
