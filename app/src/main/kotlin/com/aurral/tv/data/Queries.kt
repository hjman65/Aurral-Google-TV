package com.aurral.tv.data

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.aurral.tv.core.ApiException
import com.aurral.tv.core.AurralApi
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle

/**
 * Results kept for the whole session, so going back to a screen shows it at
 * once, with the focus where it was, while it refreshes behind.
 */
class QueryCache {
    private class Entry(val value: Any?, val at: Long)

    private val entries = HashMap<Any, Entry>()
    private val paged = HashMap<Any, Paged<*>>()

    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: Any): Pair<T, Long>? = entries[key]?.let { it.value as T to it.at }

    fun put(key: Any, value: Any?) {
        entries[key] = Entry(value, SystemClock.elapsedRealtime())
    }

    fun invalidate(prefix: String) {
        entries.keys.removeAll { it.toString().startsWith(prefix) }
        paged.keys.removeAll { it.toString().startsWith(prefix) }
    }

    /**
     * Forgets what was read of [serverUrl]'s Library, after songs or albums
     * came into it. Paged lists are kept, so a screen comes back where it was,
     * but read again the next time one shows.
     */
    fun libraryChanged(serverUrl: String) {
        entries.keys.removeAll { key -> LIBRARY_KEYS.any { key.toString().startsWith("$serverUrl|$it") } }
        for ((key, list) in paged) if (LIBRARY_KEYS.any { key.toString().startsWith("$serverUrl|$it") }) list.stale = true
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> paged(key: Any, create: () -> Paged<T>): Paged<T> = paged.getOrPut(key, create) as Paged<T>

    fun clear() {
        entries.clear()
        paged.clear()
    }
}

/** Query keys whose answers change when songs or albums come into the Library. */
private val LIBRARY_KEYS = listOf("library/", "albums/", "album/", "artist/lib/")

private fun dependsOnLibrary(key: String) = LIBRARY_KEYS.any { key.startsWith(it) }

/** One read's state as a screen sees it. */
@Stable
class Query<T>(initial: T?) {
    var data by mutableStateOf(initial)
        internal set
    var error by mutableStateOf<Throwable?>(null)
        internal set
    var loading by mutableStateOf(initial == null)
        internal set
    internal var version by mutableIntStateOf(0)

    fun refresh() {
        version += 1
    }
}

/**
 * Reads [key] with [fetch], from the cache when it is younger than [staleMs],
 * and refetches it when the screen comes back after that.
 */
@Composable
fun <T> query(key: String, staleMs: Long = 60_000, fetch: suspend (AurralApi) -> T): Query<T> {
    val app = LocalApp.current
    val api = LocalApi.current
    val fullKey = "${api.serverUrl}|$key"
    val cached = remember(fullKey) { app.cache.get<T>(fullKey) }
    val state = remember(fullKey) { Query(cached?.first) }
    // A screen showing the Library reads it again when new songs come in.
    val changes by app.libraryChanges.collectAsState()
    val libraryRev = if (dependsOnLibrary(key)) changes else 0
    val readAt = remember(fullKey) { intArrayOf(libraryRev) }
    LaunchedEffect(fullKey, state.version, libraryRev) {
        val fresh = cached != null && SystemClock.elapsedRealtime() - cached.second < staleMs
        if (state.version == 0 && fresh && readAt[0] == libraryRev) return@LaunchedEffect
        readAt[0] = libraryRev
        state.loading = state.data == null
        // After a change in the Library there may not be another to prompt a new read, so a failed one is tried again.
        var tries = if (dependsOnLibrary(key) && state.data != null) RELOAD_TRIES else 1
        while (true) {
            try {
                val value = fetch(api)
                app.cache.put(fullKey, value)
                state.data = value
                state.error = null
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Aurral", "Loading $key failed", e)
                state.error = e
            } finally {
                state.loading = false
            }
            if (--tries == 0) break
            delay(RETRY_MS)
        }
    }
    return state
}

/** How often a read after a change in the Library is tried, and how long it waits in between. */
private const val RELOAD_TRIES = 3
private const val RETRY_MS = 5_000L

/** How many pages are asked for together when many are read. */
private const val PAGES_AT_ONCE = 6

/** One page of a paged list: its items and whether there are more. */
data class PageResult<T>(val items: List<T>, val hasMore: Boolean, val total: Int? = null)

/** A list read a page at a time as the listener scrolls toward its end. */
@Stable
class Paged<T>(
    private val keyOf: ((T) -> Any)? = null,
    private val retryMs: Long = RETRY_MS,
    private val fetch: suspend (page: Int) -> PageResult<T>,
) {
    // Pages are read by offset, so an item can come round again when the
    // Library changes between reads; it is shown once.
    private val seen = HashSet<Any>()
    val items = mutableStateListOf<T>()
    var hasMore by mutableStateOf(true)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    private var page = 0
    private var job: Job? = null

    /** Set when the Library has changed since this list was read; it is read again when it next shows. */
    var stale = false

    /**
     * Reads again every page loaded now and swaps them in at once, so the list
     * keeps its length and the focus its place while new songs and albums
     * appear in it. A change that comes in meanwhile has it read once more, and
     * a read that fails is tried again a little later.
     */
    fun reload(scope: CoroutineScope) = reload(scope, RELOAD_TRIES)

    private fun reload(scope: CoroutineScope, tries: Int) {
        stale = true
        // Whatever is being read now sees to it once done, so the two don't mix.
        if (loading) return
        loading = true
        stale = false
        job = scope.launch {
            var failed = false
            try {
                val results = ArrayList<PageResult<T>>()
                for (some in (1..page.coerceAtLeast(1)).chunked(PAGES_AT_ONCE)) {
                    results += coroutineScope { some.map { async { fetch(it) } }.awaitAll() }
                    if (!results.last().hasMore) break
                }
                val fresh = HashSet<Any>()
                val next = results.flatMap { result -> if (keyOf == null) result.items else result.items.filter { fresh.add(keyOf.invoke(it)) } }
                seen.clear()
                seen.addAll(fresh)
                if (next != items.toList()) {
                    items.clear()
                    items.addAll(next)
                }
                page = results.size
                hasMore = results.last().hasMore && results.last().items.isNotEmpty()
                total = results.last().total ?: total
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The list as it was stays.
                Log.e("Aurral", "Reading a list again failed", e)
                failed = true
                stale = true
            } finally {
                loading = false
            }
            if (!stale) return@launch
            if (!failed) reload(scope)
            else if (tries > 1) scope.launch {
                delay(retryMs)
                if (stale) reload(scope, tries - 1)
            }
        }
    }

    val isEmptyAndDone: Boolean get() = items.isEmpty() && !hasMore && !loading

    /** After a failed page, tries it again. */
    fun retry(scope: CoroutineScope) {
        if (loading) return
        error = null
        hasMore = true
        loadMore(scope)
    }

    /** Loads until [find] places an item, or to the end, for a jump far down the list. */
    suspend fun loadUntil(scope: CoroutineScope, find: (List<T>) -> Int?): Int? {
        while (true) {
            find(items)?.let { return it }
            if (!hasMore) return items.lastIndex.takeIf { it >= 0 }
            loadMore(scope, pages = PAGES_AT_ONCE)
            job?.join()
        }
    }

    /** Reads the next page, or several at once. */
    fun loadMore(scope: CoroutineScope, pages: Int = 1) {
        if (loading || !hasMore) return
        loading = true
        job = scope.launch {
            try {
                val results = coroutineScope { (1..pages).map { async { fetch(page + it) } }.awaitAll() }
                for (result in results) {
                    if (!hasMore) break
                    page += 1
                    items.addAll(if (keyOf == null) result.items else result.items.filter { seen.add(keyOf.invoke(it)) })
                    hasMore = result.hasMore && result.items.isNotEmpty()
                    total = result.total ?: total
                }
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Aurral", "Loading a page failed", e)
                error = e
                hasMore = false
            } finally {
                loading = false
            }
            // The Library changed while that page was read.
            if (stale && error == null) reload(scope)
        }
    }
}

/** A paged list kept in the session cache under [key]. */
@Composable
fun <T> paged(key: String, keyOf: ((T) -> Any)? = null, fetch: suspend (AurralApi, Int) -> PageResult<T>): Paged<T> {
    val app = LocalApp.current
    val api = LocalApi.current
    val list = remember("${api.serverUrl}|$key") {
        app.cache.paged("${api.serverUrl}|$key") { Paged(keyOf) { page -> fetch(api, page) } }
    }
    val changes by app.libraryChanges.collectAsState()
    LaunchedEffect(list, changes) {
        when {
            list.items.isEmpty() && !list.loading -> { list.stale = false; list.loadMore(app.scope) }
            list.stale -> list.reload(app.scope)
        }
    }
    return list
}

/** A sentence for an error, for the screen to show. */
fun Throwable.friendly(): String = when (this) {
    is ApiException -> when {
        status == 403 -> "Your account isn't allowed to do that."
        status == 404 -> "That isn't on the server any more."
        status == 503 -> message.ifBlank { "The metadata server isn't answering right now." }
        else -> message
    }
    else -> "Something went wrong (${this::class.simpleName}${message?.let { ": $it" } ?: ""})."
}

/**
 * Looks every little while, while the app is on screen, for songs or albums
 * that came into the Library, such as downloads finishing, and has the screens
 * that show it read it again, so new ones turn up in Recently added and the
 * Library without leaving and coming back.
 */
@Composable
fun WatchLibrary() {
    val app = LocalApp.current
    val api = LocalApi.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(api, lifecycle) {
        var last: String? = null
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                val mark = try {
                    libraryMark(api)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (mark != null) {
                    if (last != null && mark != last) app.libraryChanged()
                    last = mark
                }
                delay(LIBRARY_CHECK_MS)
            }
        }
    }
}

private const val LIBRARY_CHECK_MS = 15_000L

/** What changes when a song finishes downloading or an album is added: counts and the newest of each. */
private suspend fun libraryMark(api: AurralApi): String = coroutineScope {
    val tracks = async { api.library("tracks", pageSize = 1, sort = "newest", direction = "asc", availableOnly = true) }
    val albums = async { api.library("albums", pageSize = 1, sort = "newest", direction = "asc") }
    val t = tracks.await()
    val a = albums.await()
    "${t.total}|${t.tracks.firstOrNull()?.id}|${a.total}|${a.albums.firstOrNull()?.id}|${a.albums.firstOrNull()?.trackCount}"
}
