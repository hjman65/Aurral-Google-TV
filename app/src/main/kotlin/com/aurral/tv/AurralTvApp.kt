package com.aurral.tv

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.bitmapFactoryMaxParallelism
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.Session
import com.aurral.tv.core.defaultHttpClient
import com.aurral.tv.core.forSession
import com.aurral.tv.data.AppStore
import com.aurral.tv.data.Favorites
import com.aurral.tv.data.QueryCache
import com.aurral.tv.ui.components.Toaster
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * The app's long-lived pieces: the signed-in session, one HTTP client that
 * authenticates to the session's server, and caches that outlive a screen.
 */
class AurralTvApp : Application(), SingletonImageLoader.Factory {
    lateinit var store: AppStore
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val http: OkHttpClient by lazy {
        defaultHttpClient("AurralTV/${BuildConfig.VERSION_NAME} (Android TV)") { store.session.value }
    }

    val cache = QueryCache()
    val favorites = Favorites()
    val toaster = Toaster()

    /** Checks GitHub for a newer version when asked, from Settings → About. */
    val updater by lazy { com.aurral.tv.data.Updater(this, scope) }

    private val _api = MutableStateFlow<AurralApi?>(null)
    /** The API of the signed-in server, or null while signed out. */
    val api: StateFlow<AurralApi?> = _api.asStateFlow()

    /** Set when the app opens with more than one user saved, to ask who is listening. */
    val askWhoIsListening = MutableStateFlow(false)

    /** Set while adding a user whose Library is on another Aurral server, so the sign-in screen asks for its address. */
    val addingServer = MutableStateFlow(false)

    private var favoritesJob: Job? = null

    /** Why the last session ended on its own, shown on the sign-in screen. */
    val signedOutReason = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        store = AppStore(getSharedPreferences("aurral", Context.MODE_PRIVATE))
        store.session.value?.let { bind(it) }
    }

    private fun bind(session: Session) {
        // Signs its requests as this session even after a switch, with any
        // proxy headers changed in Settings since.
        val client = http.forSession {
            store.session.value?.takeIf { it.serverUrl == session.serverUrl && it.token == session.token } ?: session
        }
        val api = AurralApi(client, session.serverUrl)
        api.onUnauthorized = {
            // A late answer to a user switched away from mustn't sign out the current one.
            scope.launch { if (_api.value === api) signOut(remote = false, reason = "Your session on ${session.serverUrl} ended. Sign in again.") }
        }
        _api.value = api
        favoritesJob?.cancel()
        favoritesJob = scope.launch { favorites.load(api) }
    }

    fun signIn(session: Session) {
        cache.clear()
        favorites.clear()
        signedOutReason.value = null
        addingServer.value = false
        store.lastAddress = session.serverUrl
        // Signing in again as a saved user replaces the saved copy.
        store.saveAccounts(store.accounts.value.filterNot { sameAccount(it, session) })
        store.saveSession(session)
        bind(session)
    }

    /**
     * Keeps the signed-in user on this TV and goes to the sign-in screen to add
     * another. Their session stays open on the server, so switching back needs
     * no password. With [otherServer], the new user is on a different Aurral
     * server, as when each Library has its own.
     */
    fun addUser(otherServer: Boolean = false) {
        val current = store.session.value ?: return
        keep(current)
        favoritesJob?.cancel()
        addingServer.value = otherServer
        _api.value = null
        store.saveSession(null)
        cache.clear()
        favorites.clear()
        signedOutReason.value = null
    }

    /** Switches to a user saved on this TV, on whichever server they are, keeping the one signed in now. */
    fun switchTo(account: Session) {
        store.session.value?.let { keep(it) }
        signIn(account)
    }

    private fun keep(session: Session) {
        store.saveAccounts(store.accounts.value.filterNot { sameAccount(it, session) } + session)
    }

    /** Whether two sessions are the same user on the same server. */
    fun sameAccount(a: Session, b: Session): Boolean =
        a.serverUrl == b.serverUrl && a.user?.id == b.user?.id && a.user?.username == b.user?.username

    /** Refreshes what the server says about itself and the user, keeping the session. */
    fun updateSession(transform: (Session) -> Session) {
        val current = store.session.value ?: return
        store.saveSession(transform(current))
    }

    suspend fun signOut(remote: Boolean = true, reason: String? = null) {
        val api = _api.value
        if (_api.value == null && store.session.value == null) return
        if (remote && store.session.value?.token != null) runCatching { api?.logout() }
        favoritesJob?.cancel()
        _api.value = null
        store.saveSession(null)
        cache.clear()
        favorites.clear()
        signedOutReason.value = reason
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.20).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("artwork"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            // Decoding covers on every core of a TV leaves none to draw the screen with.
            .bitmapFactoryMaxParallelism(2)
            .crossfade(true)
            .build()
}

val Context.aurralApp: AurralTvApp get() = applicationContext as AurralTvApp
