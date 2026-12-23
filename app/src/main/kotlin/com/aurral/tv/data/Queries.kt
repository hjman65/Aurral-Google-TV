package com.aurral.tv.data

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

    @Suppress("UNCHECKED_CAST")
    fun <T> paged(key: Any, create: () -> Paged<T>): Paged<T> = paged.getOrPut(key, create) as Paged<T>

    fun clear() {
        entries.clear()
        paged.clear()
    }
}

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
    LaunchedEffect(fullKey, state.version) {
        val fresh = cached != null && SystemClock.elapsedRealtime() - cached.second < staleMs
        if (state.version == 0 && fresh) return@LaunchedEffect
        state.loading = state.data == null
        try {
            val value = fetch(api)
            app.cache.put(fullKey, value)
            state.data = value
            state.error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Aurral", "Loading $key failed", e)
            state.error = e
        } finally {
            state.loading = false
        }
    }
    return state
}

/** One page of a paged list: its items and whether there are more. */
data class PageResult<T>(val items: List<T>, val hasMore: Boolean, val total: Int? = null)

/** A list read a page at a time as the listener scrolls toward its end. */
@Stable
class Paged<T>(
    private val keyOf: ((T) -> Any)? = null,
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
            loadMore(scope, pages = 6)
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
    LaunchedEffect(list) { if (list.items.isEmpty()) list.loadMore(app.scope) }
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
