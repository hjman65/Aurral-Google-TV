package com.aurral.tv.data

import android.content.SharedPreferences
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStoreTest {
    private val prefs = MemoryPrefs()
    private val ana = Session("http://one", token = "a", user = User(1, "ana"))
    private val ben = Session("http://one", token = "b", user = User(2, "ben"))
    /** The same id on another server is somebody else. */
    private val anaElsewhere = Session("http://two", token = "c", user = User(1, "ana"))

    @Test fun `each user has their own settings, on each server`() {
        val store = AppStore(prefs)
        store.saveSession(ana)
        store.updateSettings { it.copy(crossfadeSeconds = 8, idleDrift = IdleDrift.LARGE) }
        store.updateAppearance { it.copy(light = true) }
        store.saveLibraryFilter("songs", LibraryFilter(favorites = true))

        for (other in listOf(ben, anaElsewhere)) {
            store.saveSession(other)
            assertEquals(PlaybackSettings(), store.settings.value)
            assertEquals(Appearance(), store.appearance.value)
            assertEquals(LibraryFilter(), store.libraryFilter("songs"))
        }
        store.updateSettings { it.copy(crossfadeSeconds = 3) }

        store.saveSession(ana)
        assertEquals(8, store.settings.value.crossfadeSeconds)
        assertEquals(IdleDrift.LARGE, store.settings.value.idleDrift)
        assertTrue(store.appearance.value.light)
        assertTrue(store.libraryFilter("songs").favorites)
    }

    @Test fun `hidden albums are kept for each user, and can come back`() {
        val wrong = HiddenRelease("artist", "Aries", "1", "Not theirs")
        AppStore(prefs).apply {
            saveSession(ana)
            hideRelease(wrong)
            // The same album can still be on someone else's page.
            hideRelease(wrong.copy(artistMbid = "other"))
            showRelease(wrong.copy(artistMbid = "other"))
        }
        val store = AppStore(prefs)
        assertEquals(listOf(wrong), store.hiddenReleases.value)
        store.saveSession(ben)
        assertTrue(store.hiddenReleases.value.isEmpty())
        store.saveSession(ana)
        store.showRelease(wrong)
        assertTrue(AppStore(prefs).hiddenReleases.value.isEmpty())
    }

    @Test fun `what the saved queue came from is kept for each user`() {
        AppStore(prefs).apply {
            saveSession(ana)
            saveQueueSource(LibrarySource(favorite = true, genre = "jazz"), listOf("lib:1"))
        }
        val store = AppStore(prefs)
        assertEquals(LibrarySource(favorite = true, genre = "jazz"), store.queueSource)
        store.saveSession(ben)
        assertNull(store.queueSource)
    }

    @Test fun `a queue handed back by a phone is still known to come from the Library`() {
        val all = LibrarySource()
        val songs = (1..300).map { "lib:$it" }
        AppStore(prefs).apply {
            saveSession(ana)
            saveQueueSource(all, songs)
        }
        val store = AppStore(prefs)
        assertEquals(all, store.queueSourceOf(songs))
        assertEquals(all, store.queueSourceOf(songs.subList(40, 60).shuffled()))
        assertEquals(all, store.queueSourceOf(songs.take(100) + "lib:999"))
        // An album from it, and something else altogether.
        assertNull(store.queueSourceOf(songs.take(12)))
        assertNull(store.queueSourceOf((500..600).map { "lib:$it" }))
        store.saveQueueSource(null, songs)
        assertNull(store.queueSourceOf(songs))
    }

    @Test fun `settings outlast signing out and closing the app`() {
        AppStore(prefs).apply {
            saveSession(ana)
            updateSettings { it.copy(autoplay = false) }
            updateAppearance { it.copy(accent = 0xFF0000) }
            saveSession(null)
        }
        val store = AppStore(prefs)
        assertEquals(PlaybackSettings(), store.settings.value)
        store.saveSession(ana)
        assertFalse(store.settings.value.autoplay)
        assertEquals(0xFF0000, AppStore(prefs).appearance.value.accent)
    }

    @Test fun `a removed user leaves nothing here, and nobody else loses anything`() {
        val store = AppStore(prefs)
        for ((user, seconds) in listOf(ben to 4, anaElsewhere to 6, ana to 8)) {
            store.saveSession(user)
            store.updateSettings { it.copy(crossfadeSeconds = seconds) }
        }
        store.saveAccounts(listOf(ben, anaElsewhere))
        // Their token may have changed since.
        store.removeAccount(ben.copy(token = "newer"))

        assertEquals(ana, store.session.value)
        val reopened = AppStore(prefs)
        assertEquals(listOf(anaElsewhere), reopened.accounts.value)
        assertFalse(prefs.values.values.any { "ben" in it.toString() || "http://one|2" in it.toString() })
        assertEquals(8, reopened.settings.value.crossfadeSeconds)
        reopened.saveSession(anaElsewhere)
        assertEquals(6, reopened.settings.value.crossfadeSeconds)
        reopened.saveSession(ben)
        assertEquals(PlaybackSettings(), reopened.settings.value)
    }

    @Test fun `settings everyone shared become each user's own`() {
        shared()
        prefs.values["session"] = AurralJson.encodeToString(ana)
        prefs.values["accounts"] = AurralJson.encodeToString(listOf(ben))
        val store = AppStore(prefs)
        for (user in listOf(ana, ben)) {
            store.saveSession(user)
            assertEquals(5, store.settings.value.crossfadeSeconds)
            assertTrue(store.appearance.value.light)
            assertEquals("missing", store.libraryFilter("albums").status)
        }
        store.updateSettings { it.copy(crossfadeSeconds = 0) }
        AppStore(prefs).run {
            saveSession(ana)
            assertEquals(5, settings.value.crossfadeSeconds)
            saveSession(anaElsewhere)
            assertEquals(PlaybackSettings(), settings.value)
        }
        assertNull(prefs.values["settings"])
    }

    @Test fun `with nobody signed in, the next user gets the shared settings, and only they do`() {
        shared()
        AppStore(prefs)
        val store = AppStore(prefs)
        store.saveSession(ana)
        assertEquals(5, store.settings.value.crossfadeSeconds)
        store.saveSession(ben)
        assertEquals(PlaybackSettings(), store.settings.value)
    }

    @Test fun `a look already kept for a user wins over the shared one`() {
        shared()
        prefs.values["session"] = AurralJson.encodeToString(ana)
        prefs.values["looks"] = AurralJson.encodeToString(mapOf("http://one|1" to Appearance(accent = 0x123456)))
        val store = AppStore(prefs)
        assertEquals(Appearance(accent = 0x123456), store.appearance.value)
        assertEquals(5, store.settings.value.crossfadeSeconds)
    }

    private fun shared() {
        prefs.values["settings"] = AurralJson.encodeToString(PlaybackSettings(crossfadeSeconds = 5))
        prefs.values["appearance"] = AurralJson.encodeToString(Appearance(light = true))
        prefs.values["libraryFilters"] = AurralJson.encodeToString(mapOf("albums" to LibraryFilter(status = "missing")))
    }
}

/** Preferences held in memory. */
internal class MemoryPrefs : SharedPreferences {
    val values = HashMap<String, Any?>()

    override fun getAll(): Map<String, *> = values
    override fun getString(key: String, default: String?) = values[key] as String? ?: default
    override fun getBoolean(key: String, default: Boolean) = values[key] as Boolean? ?: default
    override fun getInt(key: String, default: Int) = values[key] as Int? ?: default
    override fun getLong(key: String, default: Long) = values[key] as Long? ?: default
    override fun getFloat(key: String, default: Float) = values[key] as Float? ?: default
    override fun getStringSet(key: String, default: Set<String>?): Set<String>? = default
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    override fun edit() = object : SharedPreferences.Editor {
        private fun put(key: String, value: Any?) = apply { values[key] = value }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, value: Set<String>?) = put(key, value)
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = apply { values.remove(key) }
        override fun clear() = apply { values.clear() }
        override fun commit() = true
        override fun apply() = Unit
    }
}
