package com.aurral.tv.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.aurral.tv.BuildConfig
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.compareVersions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Checks this app's GitHub releases for a newer version, downloads its APK
 * and hands it to Android's installer. Nothing happens until the user asks:
 * the only server it talks to is GitHub, and it sends nothing about the user.
 */
class Updater(private val context: Context, private val scope: CoroutineScope) {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val version: String) : State
        data class Available(val version: String, val url: String, val size: Long) : State
        data class Downloading(val version: String, val percent: Int) : State
        data class Ready(val version: String, val file: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null
    @Volatile private var call: Call? = null
    @Volatile private var received = 0L
    @Volatile private var stalled = false
    @Volatile private var cancelled = false

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val folder get() = File(context.cacheDir, "updates")

    /** Asks GitHub for the latest release. A [quiet] check, as at launch, goes back to idle when it fails. */
    fun check(quiet: Boolean = false) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = State.Checking
            _state.value = try {
                withContext(Dispatchers.IO) { folder.deleteRecursively() }
                val release = latestRelease()
                val version = release.tagName.removePrefix("v")
                val asset = release.assets.firstOrNull { it.name == ASSET }
                when {
                    compareVersions(version, BuildConfig.VERSION_NAME) <= 0 -> State.UpToDate(BuildConfig.VERSION_NAME)
                    asset == null -> if (quiet) State.Idle else State.Failed("Version $version has no $ASSET to download yet. Try again later.")
                    else -> State.Available(version, asset.url, asset.size)
                }
            } catch (e: Exception) {
                if (quiet) State.Idle
                else State.Failed("Couldn't reach GitHub to check for updates. Check the TV's internet connection and try again.")
            }
        }
    }

    /** Downloads the update, checks it, then opens the installer. */
    fun download(available: State.Available) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = State.Downloading(available.version, 0)
            received = 0L
            stalled = false
            // A download that stops moving fails instead of waiting forever.
            val watchdog = launch {
                var last = -1L
                while (true) {
                    delay(STALL_MS)
                    if (received == last) {
                        Log.w(TAG, "No progress for ${STALL_MS / 1000} s at $received bytes; giving up")
                        stalled = true
                        call?.cancel()
                        break
                    }
                    last = received
                }
            }
            _state.value = try {
                val file = withContext(Dispatchers.IO) { fetch(available) }
                verify(file)
                Log.i(TAG, "Downloaded and checked ${available.version}")
                State.Ready(available.version, file)
            } catch (e: UpdateException) {
                Log.w(TAG, "Update refused: ${e.message}")
                State.Failed(e.message.orEmpty())
            } catch (e: Exception) {
                Log.w(TAG, "Download failed after $received bytes", e)
                when {
                    cancelled -> available
                    stalled -> State.Failed("The download stopped moving. Check the TV's internet connection, then press here to try again.")
                    else -> State.Failed("The download didn't finish. Check the TV's internet connection, then press here to try again.")
                }
            } finally {
                watchdog.cancel()
                call = null
                cancelled = false
            }
            (_state.value as? State.Ready)?.let { install(it) }
        }
    }

    /** Stops a download in progress and offers the update again. */
    fun cancel() {
        cancelled = true
        call?.cancel()
    }

    /**
     * Opens Android's installer for a downloaded update. Android first asks,
     * once, to allow this app to install apps; the user then presses Update again.
     */
    fun install(ready: State.Ready) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val allow = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(allow)
                _state.value = ready
            } catch (e: ActivityNotFoundException) {
                _state.value = State.Failed(
                    "Allow Aurral TV to install apps in the TV's Settings (Apps → Security & restrictions → Unknown sources), then try again.",
                )
            }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", ready.file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            _state.value = State.Failed("This TV has no app installer to open the update. Install it with Downloader instead.")
        }
    }

    private suspend fun latestRelease(): Release = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AurralTV/${BuildConfig.VERSION_NAME}")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("GitHub answered ${response.code}")
            AurralJson.decodeFromString(Release.serializer(), response.body.string())
        }
    }

    private fun fetch(available: State.Available): File {
        if (!available.url.startsWith("https://github.com/$REPO/releases/download/")) {
            throw UpdateException("The update's download link doesn't point at this app's releases, so it wasn't downloaded.")
        }
        folder.mkdirs()
        val file = File(folder, ASSET)
        val request = Request.Builder().url(available.url).header("User-Agent", "AurralTV/${BuildConfig.VERSION_NAME}").build()
        // Plain HTTP/1.1 for the file itself: one stream, which some TV and emulator networks handle better.
        val client = http.newBuilder().protocols(listOf(Protocol.HTTP_1_1)).callTimeout(10, TimeUnit.MINUTES).build()
        val newCall = client.newCall(request).also { call = it }
        if (cancelled) newCall.cancel()
        newCall.execute().use { response ->
            if (!response.isSuccessful) error("GitHub answered ${response.code}")
            val body = response.body
            val total = body.contentLength().takeIf { it > 0 } ?: available.size
            Log.i(TAG, "Downloading ${available.version} from ${response.request.url.host}: $total bytes over ${response.protocol}")
            if (total > MAX_BYTES) throw UpdateException("The update is larger than expected, so it wasn't downloaded.")
            body.byteStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read = 0L
                    var shown = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > MAX_BYTES) throw UpdateException("The update is larger than expected, so it wasn't downloaded.")
                        output.write(buffer, 0, n)
                        received = read
                        val percent = if (total > 0) (read * 100 / total).toInt().coerceIn(0, 100) else 0
                        if (percent != shown) {
                            shown = percent
                            _state.value = State.Downloading(available.version, percent)
                        }
                    }
                }
            }
        }
        return file
    }

    /**
     * Makes sure the file is this app, newer, and signed with the same key.
     * Android refuses a differently signed update anyway; this says why up front.
     */
    private fun verify(file: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val archive = pm.getPackageArchiveInfo(file.path, flags)
            ?: throw UpdateException("The downloaded file isn't a valid app. Try again later.")
        if (archive.packageName != context.packageName) {
            throw UpdateException(
                if (context.packageName.endsWith(".debug")) "This is a test build, so it can't update itself. Install the release from GitHub instead."
                else "The downloaded file is a different app, so it wasn't installed.",
            )
        }
        val installed = pm.getPackageInfo(context.packageName, flags)
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
            throw UpdateException("The download isn't newer than this version, so there's nothing to install.")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && signers(archive) != signers(installed)) {
            throw UpdateException("The update isn't signed with this app's key, so it wasn't installed.")
        }
    }

    private fun signers(info: PackageInfo): Set<String>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()?.takeIf { it.isNotEmpty() }
        } else null

    private class UpdateException(message: String) : Exception(message)

    @Serializable
    private data class Release(
        @SerialName("tag_name") val tagName: String,
        val assets: List<Asset> = emptyList(),
    )

    @Serializable
    private data class Asset(
        val name: String,
        @SerialName("browser_download_url") val url: String,
        val size: Long = 0,
    )

    companion object {
        private const val REPO = "hjman65/Aurral-Google-TV"
        private const val ASSET = "aurral-tv.apk"
        private const val APK_TYPE = "application/vnd.android.package-archive"
        private const val MAX_BYTES = 100L * 1024 * 1024
        private const val STALL_MS = 20_000L
        private const val TAG = "AurralUpdater"
    }
}
