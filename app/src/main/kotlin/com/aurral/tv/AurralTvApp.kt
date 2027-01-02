package com.aurral.tv

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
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
import com.aurral.tv.core.HeldPlay
import com.aurral.tv.core.PlayOutbox
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.core.VoiceRequest
import com.aurral.tv.core.connectWriterId
import com.aurral.tv.core.defaultHttpClient
import com.aurral.tv.core.forSession
import com.aurral.tv.data.AppStore
import com.aurral.tv.data.Favorites
import com.aurral.tv.data.ProblemLog
import com.aurral.tv.data.QueryCache
import com.aurral.tv.playback.QueueOrder
import com.aurral.tv.playback.SongProblem
import com.aurral.tv.ui.components.Toaster
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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

    /** The TV's own name, as its settings show it. */
    val deviceName: String
        get() = runCatching { Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    /** What this TV saves the queue as and joins the account's players under, so they know both are the same TV. */
    val connectWriterId: String get() = connectWriterId(deviceName, store.deviceTag)

    /** The order the queue had before it was shuffled, for the screen and for remote players alike. */
    val queueOrder = QueueOrder()

    /** MBIDs of new songs radio offered that the server then couldn't find. */
    val missingNewSongs = LinkedHashSet<String>()

    /** How often radio has a song the Library doesn't have, as the user chose; never on a server that can't find them. */
    val newSongEvery: Int
        get() = if (store.session.value?.hasFeature("radioNewSongs") == true) store.settings.value.newSongEvery else com.aurral.tv.core.NewSongs.OFF

    /** What the player last handed to Android, such as `16-bit · 44.1 kHz`, for a song's About. */
    @Volatile var audioOutput: String? = null

    /** What was wrong with the last song that failed, for Now Playing to say. */
    @Volatile var songProblem: SongProblem? = null

    /** The queue entry [songProblem] is about. The player may have gone on to the next one by the time the screen hears of it. */
    @Volatile var failedEntry: String? = null

    /** The phone or web player working this TV, for Now Playing to name; null once the TV's own remote takes over. */
    val controlledFrom = MutableStateFlow<RemoteController?>(null)

    /** Set while the music waits for the server to come back, to carry on where it was. */
    val waitingForServer = MutableStateFlow(false)

    /** Something asked for by voice, for the signed-in screen to play. */
    val voiceRequest = MutableStateFlow<VoiceRequest?>(null)

    /** What Search should look for when it opens, after a request that matched nothing. */
    val searchFor = MutableStateFlow<String?>(null)

    /** Goes up when the user's playlists have changed, so screens showing them read them again. */
    val playlistChanges = MutableStateFlow(0)

    /** Goes up when songs or albums came into the Library, so screens showing it read it again. */
    val libraryChanges = MutableStateFlow(0)

    /** Forgets what was read of the Library and has the screens showing it read it again. */
    fun libraryChanged() {
        _api.value?.let { cache.libraryChanged(it.serverUrl) }
        libraryChanges.value += 1
    }

    /** Goes up when songs or albums were deleted, for screens that otherwise keep what they read. */
    val libraryDeletions = MutableStateFlow(0)

    /** The same after songs or albums were deleted, which may also have been in searches and playlists. */
    fun libraryDeleted() {
        _api.value?.let { api -> listOf("search", "artist/popular/").forEach { cache.invalidate("${api.serverUrl}|$it") } }
        libraryDeletions.value += 1
        libraryChanged()
        playlistsChanged()
    }

    /** Goes up when the server has taken a play, so Home reads Recently played again. */
    val playsTaken = MutableStateFlow(0)

    /** Plays the server hasn't been told about yet. Kept on the TV, so closing the app doesn't lose them. */
    private val outbox by lazy { PlayOutbox(store.heldPlays, { store.heldPlays = it }) }

    /** What went wrong lately, for Settings → Recent problems. */
    val problems by lazy { ProblemLog(getSharedPreferences("problems", Context.MODE_PRIVATE)) }

    /** Notes a problem of the signed-in user's, with [song] when it is about one. */
    fun noteProblem(text: String, song: Track? = null) =
        problems.add(text, song?.let { "${it.title}, ${it.artist}" }, ProblemLog.ownerOf(store.session.value))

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
        // Any left from when the server was last out of reach.
        sendPlays()
    }

    /** Tells the server of a play, now or as soon as it can be reached. */
    fun recordPlay(play: HeldPlay) {
        outbox.add(play)
        sendPlays()
    }

    /** Sends any plays being held, each as the user it belongs to. */
    fun sendPlays() {
        if (outbox.size == 0) return
        scope.launch {
            outbox.flush { play ->
                val current = store.session.value
                val session = (listOfNotNull(current) + store.accounts.value)
                    .firstOrNull { it.serverUrl == play.serverUrl && it.user?.id == play.userId } ?: return@flush false
                val api = _api.value.takeIf { session === current } ?: AurralApi(http.forSession { session }, session.serverUrl)
                api.recordPlay(play.track, play.playedAt, PLAY_SOURCE)
                cache.expire("${play.serverUrl}|albums/played")
                playsTaken.value += 1
                true
            }
        }
    }

    /**
     * Has screens read the playlists again. Aurral answers a change before it
     * has made it, so they look more than once.
     */
    fun playlistsChanged() {
        scope.launch {
            for (wait in listOf(400L, 1_200L, 3_000L)) {
                delay(wait)
                cache.invalidate("${_api.value?.serverUrl}|playlist")
                playlistChanges.value += 1
            }
        }
    }

    fun signIn(session: Session) {
        cache.clear()
        favorites.clear()
        signedOutReason.value = null
        addingServer.value = false
        store.lastAddress = session.serverUrl
        // Signing in again as a saved user replaces the saved copy.
        store.saveAccounts(store.accounts.value.filterNot { it.isSameUser(session) })
        // What the last server couldn't convert says nothing about this one.
        com.aurral.tv.playback.MediaItems.conversionFailed = false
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
        store.saveAccounts(store.accounts.value.filterNot { it.isSameUser(session) } + session)
    }

    /**
     * Takes another user off this TV and ends their session on its server. The
     * TV forgets them even when that server can't be reached.
     */
    fun removeAccount(account: Session) {
        if (store.session.value?.isSameUser(account) == true) return
        store.removeAccount(account)
        problems.clear(ProblemLog.ownerOf(account))
        outbox.forget(account.serverUrl, account.user?.id)
        if (account.token != null) scope.launch { runCatching { AurralApi(http.forSession { account }, account.serverUrl).logout() } }
    }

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
            // Covers wait in a line of their own, so a screenful of them doesn't hold up the lists.
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http.newBuilder().dispatcher(okhttp3.Dispatcher()).build() })) }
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

/** What Aurral stores as a play's source. */
private const val PLAY_SOURCE = "google-tv"

/** Another of the account's players, as it's called there. */
data class RemoteController(val clientId: String, val name: String, val isPhone: Boolean)

val Context.aurralApp: AurralTvApp get() = applicationContext as AurralTvApp
