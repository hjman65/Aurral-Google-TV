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
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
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

    /** Has [key] read again the next time a screen wants it, showing what is here until then. */
    fun expire(key: Any) {
        entries[key]?.let { entries[key] = Entry(it.value, LONG_AGO) }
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

private const val LONG_AGO = -1_000_000_000_000L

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
        var tries = RELOAD_TRIES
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
                // One the server never answered is tried again, as is one after a change in the
                // Library, which nothing else may prompt. Any other answer would be the same.
                val again = (e as? ApiException)?.status == 0 || dependsOnLibrary(key) && state.data != null
                if (!again) tries = 1
            } finally {
                state.loading = false
            }
            if (--tries == 0) break
            delay(RETRY_MS)
        }
    }
    return state
}

/** How often a failed read is tried, and how long it waits in between. */
private const val RELOAD_TRIES = 3
private const val RETRY_MS = 5_000L

/** How many pages are asked for together when many are read. */
private const val PAGES_AT_ONCE = 6

/** How many places in a list are looked at together to find a letter. */
private const val PLACES_AT_ONCE = 5

/** How many items are kept loaded beyond the ones on screen, and how many pages are read at once for that. */
private const val ITEMS_AHEAD = 300
private const val PAGES_AHEAD = 4

/** One page of a paged list: its items and whether there are more. */
data class PageResult<T>(val items: List<T>, val hasMore: Boolean, val total: Int? = null)

/**
 * A list read some pages at a time as the listener scrolls. After a jump far
 * down it holds only the pages around there, and reads the ones before them
 * as the listener scrolls up.
 */
@Stable
class Paged<T>(
    private val keyOf: ((T) -> Any)? = null,
    private val retryMs: Long = RETRY_MS,
    private val pageSize: Int = 60,
    /** Reads only the item at a place in the whole list; without it, a jump reads every page on the way. */
    private val peek: (suspend (index: Int) -> T?)? = null,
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

    /** The first and last page [items] holds. */
    private var firstPage by mutableIntStateOf(1)
    private var page = 0

    /** Where the first of [items] is in the whole list. An item keeps its place as others are read in before it. */
    var first by mutableIntStateOf(0)
        private set

    /** Whether [items] starts where the whole list does. */
    val atStart: Boolean get() = firstPage == 1

    /**
     * The place in the whole list of the item under [key], which was at [index]
     * when last drawn: others may have been read in before it since.
     */
    fun placeOf(key: Any?, index: Int): Int {
        val now = if (key == null || keyOf == null) -1 else items.indexOfFirst { keyOf.invoke(it) == key }
        return first + if (now >= 0) now else index
    }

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
                for (some in (firstPage..page.coerceAtLeast(firstPage)).chunked(PAGES_AT_ONCE)) {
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
                page = firstPage + results.size - 1
                hasMore = results.last().hasMore && results.last().items.isNotEmpty()
                total = results.last().total ?: total
                error = null
                // The list now ends before the part of it that was here.
                if (items.isEmpty() && !atStart) {
                    forget()
                    stale = true
                }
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

    /** Goes back to the start of the list, as for a screen opened anew. */
    suspend fun restart(scope: CoroutineScope) {
        job?.cancelAndJoin()
        forget()
        loadMore(scope)
    }

    private fun forget() {
        items.clear()
        seen.clear()
        firstPage = 1
        page = 0
        first = 0
        hasMore = true
        error = null
    }

    /**
     * Where [place] puts what the listener is looking for in [items], once the
     * pages around it are read. [place] gives the first item at or past it, or
     * null when the items it is given all come before. Null if it can't be read.
     */
    suspend fun find(scope: CoroutineScope, place: (List<T>) -> Int?): Int? = scope.async { locate(scope, place) }.await()

    private suspend fun locate(scope: CoroutineScope, place: (List<T>) -> Int?): Int? {
        while (loading) {
            job?.join()
            yield()
        }
        val here = place(items)
        // The first item here can be past what is looked for, when there are others before it.
        if (here != null && (here > 0 || atStart)) return here
        if (here == null && !hasMore && error == null) return items.lastIndex.takeIf { it >= 0 }
        val pages = total?.let { (it + pageSize - 1) / pageSize }
        if (peek == null || pages == null) return loadUntil(scope, place)
        loading = true
        job = currentCoroutineContext()[Job]
        try {
            val found = pageOf(pages, peek, place)
            val from = (found - 1).coerceAtLeast(1)
            val to = (found + 3).coerceIn(from, pages.coerceAtLeast(from))
            // Next to what is here already, only the rest is read, and nothing is let go.
            val joins = from in firstPage..page + 1
            val start = if (joins) page + 1 else from
            val results = coroutineScope { (start..to).map { async { fetch(it) } }.awaitAll() }
            if (!joins) {
                forget()
                firstPage = from
                page = from - 1
                first = (from - 1) * pageSize
            }
            append(results)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Aurral", "Finding a place in a list failed", e)
            return null
        } finally {
            loading = false
        }
        val index = place(items) ?: items.lastIndex.takeIf { it >= 0 }
        // The Library changed meanwhile.
        if (stale) reload(scope)
        return index
    }

    /** The page, of [pages], that what [place] looks for starts in, or right after. */
    private suspend fun pageOf(pages: Int, peek: suspend (Int) -> T?, place: (List<T>) -> Int?): Int {
        var from = 1
        var to = pages + 1
        while (to - from > 1) {
            val before = to - from
            val count = minOf(PLACES_AT_ONCE, before - 1)
            val asked = (1..count).map { from + it * before / (count + 1) }
            val starts = coroutineScope { asked.map { async { peek((it - 1) * pageSize) } }.awaitAll() }
            asked.zip(starts) { at, item ->
                if (item != null) if (place(listOf(item)) == null) from = maxOf(from, at) else to = minOf(to, at)
            }
            if (to - from == before) break
        }
        return from
    }

    private suspend fun loadUntil(scope: CoroutineScope, place: (List<T>) -> Int?): Int? {
        while (true) {
            place(items)?.let { return it }
            if (!hasMore) return items.lastIndex.takeIf { it >= 0 }
            loadMore(scope, pages = PAGES_AT_ONCE)
            job?.join()
        }
    }

    private fun append(results: List<PageResult<T>>) {
        for (result in results) {
            if (!hasMore) break
            page += 1
            items.addAll(unseen(result))
            hasMore = result.hasMore && result.items.isNotEmpty()
            total = result.total ?: total
        }
        error = null
    }

    private fun unseen(result: PageResult<T>) = if (keyOf == null) result.items else result.items.filter { seen.add(keyOf.invoke(it)) }

    /** How many pages to read after [items], with [lastVisible] of them on screen, for scrolling not to run out. */
    fun pagesWantedAfter(lastVisible: Int): Int = when {
        !hasMore -> 0
        else -> pagesFor(lastVisible + 1 + ITEMS_AHEAD - items.size)
    }

    /**
     * The same for before [items], with [firstVisible] of them on screen. Never
     * more than [most] items at once, but always a page: a list on screen looks
     * only so far for the item it was at, and jumps elsewhere if more come before it.
     */
    fun pagesWantedBefore(firstVisible: Int, most: Int): Int =
        pagesFor(ITEMS_AHEAD - firstVisible).coerceAtMost((most / pageSize).coerceAtLeast(1)).coerceAtMost(firstPage - 1)

    private fun pagesFor(count: Int) = ((count + pageSize - 1) / pageSize).coerceIn(0, PAGES_AHEAD)

    /** Reads the next page, or several at once. */
    fun loadMore(scope: CoroutineScope, pages: Int = 1) {
        if (loading || !hasMore) return
        // None past the end, when that is known.
        val left = total?.let { (it + pageSize - 1) / pageSize - page } ?: pages
        read(scope) {
            try {
                append(coroutineScope { (1..pages.coerceAtMost(left.coerceAtLeast(1))).map { async { fetch(page + it) } }.awaitAll() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Aurral", "Loading a page failed", e)
                error = e
                hasMore = false
            }
        }
    }

    /** Reads up to [pages] pages before [items]. */
    fun loadBefore(scope: CoroutineScope, pages: Int = 1) {
        if (loading || atStart) return
        read(scope) {
            try {
                val from = (firstPage - pages).coerceAtLeast(1)
                val added = coroutineScope { (from until firstPage).map { async { fetch(it) } }.awaitAll() }.flatMap(::unseen)
                items.addAll(0, added)
                first -= added.size
                firstPage = from
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Aurral", "Loading an earlier page failed", e)
                // The screen asks again as soon as this is done.
                delay(retryMs)
            }
        }
    }

    private fun read(scope: CoroutineScope, pages: suspend () -> Unit) {
        loading = true
        job = scope.launch {
            try {
                pages()
            } finally {
                loading = false
            }
            // The Library changed while that was read.
            if (stale && error == null) reload(scope)
        }
    }
}

/**
 * A paged list kept in the session cache under [key]. [fetch] reads one page,
 * [pageSize] items to each, or another number to look at a single one.
 */
@Composable
fun <T> paged(key: String, pageSize: Int, keyOf: ((T) -> Any)? = null, fetch: suspend (AurralApi, page: Int, size: Int) -> PageResult<T>): Paged<T> {
    val app = LocalApp.current
    val api = LocalApi.current
    val fullKey = "${api.serverUrl}|$key"
    val list = remember(fullKey) {
        app.cache.paged(fullKey) {
            Paged(keyOf, pageSize = pageSize, peek = { index -> fetch(api, index + 1, 1).items.firstOrNull() }) { page -> fetch(api, page, pageSize) }
        }
    }
    val changes by app.libraryChanges.collectAsState()
    // Kept with the scroll position: Back returns to where a letter led, and opening the list anew starts at its top.
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(list, changes) {
        val anew = shown != fullKey
        shown = fullKey
        when {
            anew && !list.atStart -> { list.stale = false; list.restart(app.scope) }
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
