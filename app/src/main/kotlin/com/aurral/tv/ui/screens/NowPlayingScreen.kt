package com.aurral.tv.ui.screens

import android.content.Intent
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.aurral.tv.core.ApiException
import com.aurral.tv.core.Lyrics
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.Track
import com.aurral.tv.core.formatDuration
import com.aurral.tv.core.lineAt
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.query
import com.aurral.tv.playback.MediaItems
import com.aurral.tv.playback.SHIELD_SOUND_SETTING
import com.aurral.tv.playback.SoundFix
import com.aurral.tv.playback.SoundPath
import com.aurral.tv.playback.rememberPlaybackPosition
import com.aurral.tv.playback.soundCheck
import com.aurral.tv.playback.soundPath
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.fileDetails
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.Artwork
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.TrackRow
import com.aurral.tv.ui.components.motionIn
import com.aurral.tv.ui.components.rememberFocus
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions
import kotlin.math.PI
import com.aurral.tv.data.PlayerBackground
import com.aurral.tv.ui.components.ColorBackdrop
import com.aurral.tv.ui.components.CoverBackdrop
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow

private enum class Panel { None, Lyrics, Queue }

/** Where in the queue the remote was, for coming back from the player: a song's row, or null for the buttons at the top. */
internal class QueuePlace {
    var row: FocusRequester? = null
}

private data class LyricsResult(val lyrics: Lyrics?)

@Composable
fun NowPlayingScreen() {
    val player = LocalPlayer.current
    val nav = LocalNavigator.current
    val track = player.current
    if (track == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyView("Nothing is playing", "Pick an album, a playlist or Your Radio to start.")
                Spacer(Modifier.height(16.dp))
                ActionButton("Back", null, { nav.pop() }, focusKey = "np:back", primary = true)
            }
        }
        return
    }
    var panel by rememberSaveable { mutableStateOf(Panel.None) }
    // Focus goes back to the button that opened a panel when it closes.
    val lyricsFocus = remember { FocusRequester() }
    val queueFocus = remember { FocusRequester() }
    // Left from anything in a panel goes to play/pause, not to the menu.
    val playFocus = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf<Panel?>(null) }
    val close = { returnTo = panel; panel = Panel.None }
    LaunchedEffect(returnTo) {
        val target = returnTo ?: return@LaunchedEffect
        runCatching { (if (target == Panel.Lyrics) lyricsFocus else queueFocus).requestFocus() }
        returnTo = null
    }
    BackHandler(enabled = panel != Panel.None) { close() }
    // Whether the lyrics keep the sung line in view; a new song or panel follows again.
    var lyricsFollow by remember(track.key, panel) { mutableStateOf(true) }
    // Down from the top of a panel was pressed: focus goes to the playing song, or the line being sung.
    var entering by remember(panel) { mutableStateOf(false) }
    val queuePlace = remember(panel) { QueuePlace() }

    // Left alone, the screen dims to a drifting cover. Not over lyrics, which
    // are there to be read, nor while focus is in the side menu or a dialog.
    val app = LocalApp.current
    val settings by app.store.settings.collectAsState()
    val look by app.store.appearance.collectAsState()
    val idleAfter = settings.idleAfterSeconds
    val menu = LocalMenu.current
    var idle by remember { mutableStateOf(false) }
    var inside by remember { mutableStateOf(false) }
    var presses by remember { mutableIntStateOf(0) }
    // The button that woke the screen does nothing else, however long it's held.
    var woke by remember { mutableStateOf<Key?>(null) }
    val watching = idleAfter > 0 && inside && panel != Panel.Lyrics && menu.title == null
    // The TV would dim or start its screensaver when no key is pressed for a while. Not over
    // the idle screen, nor on the way to it, while music plays; paused, the TV may rest.
    // Nor over lyrics, which are meant to be read.
    KeepScreenOn(if (panel == Panel.Lyrics) settings.keepScreenOnWithLyrics else watching && player.underWay)
    // Play or pause from a phone brings the player back too, as the remote's buttons do.
    LaunchedEffect(watching, idleAfter, presses, player.playRequested) {
        idle = false
        if (!watching) return@LaunchedEffect
        delay(idleAfter * 1_000L)
        idle = true
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(AurralColors.Background)
            .onFocusChanged { inside = it.hasFocus }
            .onPreviewKeyEvent { event ->
                val fresh = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                if (fresh) {
                    woke = event.key.takeIf { idle && it !in MediaKeys }
                    presses += 1
                    idle = false
                    // These go to the player by themselves; the rest of the TV's buttons say so as they're used.
                    if (event.key in MediaKeys) app.controlledFrom.value = null
                }
                event.key == woke
            },
    ) {
        when (look.playerBackground) {
            PlayerBackground.PLAIN -> Unit
            PlayerBackground.COLOR -> ColorBackdrop()
            PlayerBackground.COVER -> CoverBackdrop(track.artworkUrl, LocalApi.current)
            // The cover, faded far back, tints the whole screen.
            PlayerBackground.FADED -> {
                Artwork(track.artworkUrl, Modifier.fillMaxSize().alpha(0.18f), sizeHint = 256.dp, placeholder = Icons.Note, shape = RoundedCornerShape(0.dp))
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(listOf(AurralColors.Background.copy(alpha = 0.55f), AurralColors.Background.copy(alpha = 0.92f))),
                    ),
                )
            }
        }
        // The panel that is open, or the one sliding away after it closes.
        var shown by remember { mutableStateOf(Panel.Lyrics) }
        if (panel != Panel.None) shown = panel
        Box(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 40.dp)) {
            Box(Modifier.fillMaxSize().padding(end = if (panel != Panel.None) PanelWidth + PanelGap else 0.dp)) {
                // Under the idle cover the bar keeps still, since nothing there can be seen.
                CompositionLocalProvider(LocalCovered provides idle) { Player(track, panel, lyricsFocus, queueFocus, playFocus, onPanel = { panel = it }) }
                // In the space beside the cover, or on the cover when a panel leaves no other.
                AnimatedVisibility(
                    rememberServerLost(),
                    Modifier.align(if (panel == Panel.None) Alignment.TopEnd else Alignment.TopCenter),
                    enter = fadeIn(tween(300)),
                    exit = fadeOut(tween(300)),
                ) { ServerLost(playing = player.isPlaying && !track.isPreview, short = panel != Panel.None) }
            }
            // The panel slides in over the space the player gives up, so the
            // player's layout never waits on the animation.
            AnimatedVisibility(
                visible = panel != Panel.None,
                modifier = Modifier.align(Alignment.CenterEnd).width(PanelWidth).fillMaxHeight(),
                enter = slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(260)),
                exit = slideOutHorizontally(tween(180)) { it / 3 } + fadeOut(tween(140)),
            ) {
                PanelFrame(
                    if (shown == Panel.Lyrics) "Lyrics" else "Queue",
                    onClose = close,
                    playFocus = playFocus,
                    // While the lyrics are being scrolled, the line in focus has its own X.
                    showClose = !(shown == Panel.Lyrics && !lyricsFollow),
                    // Coming back from the player while lyrics follow the song lands on the X,
                    // not on a line, which would stop them following.
                    enterAtClose = shown == Panel.Lyrics && lyricsFollow,
                    modifier = Modifier.fillMaxSize(),
                    onClear = if (shown == Panel.Queue) ({ player.clearUpcoming() }) else null,
                    // A song in the queue has the header's buttons beside it.
                    hideWhileBrowsing = shown == Panel.Queue,
                    onDown = { entering = true },
                    place = queuePlace.takeIf { shown == Panel.Queue },
                ) { closeFocus, clear ->
                    when (shown) {
                        Panel.Lyrics -> LyricsPanel(track, lyricsFollow, { lyricsFollow = false }, { lyricsFollow = true }, close, closeFocus, playFocus, entering) { entering = false }
                        Panel.Queue -> QueuePanel(playFocus, queuePlace, entering, { entering = false }, clear, close)
                        Panel.None -> Unit
                    }
                }
            }
        }
        IdleNowPlaying(track, idle, settings.idleDrift, settings.idleBrightness)
    }
    // Where Back doesn't arrive as a key.
    BackHandler(enabled = idle) { presses += 1; idle = false }
}

/**
 * Whether the server has stopped answering, asked only while Now Playing is
 * on screen. One missed answer, or a few seconds of Wi-Fi trouble, isn't
 * enough: it takes three in a row, at least ten seconds from first to last.
 * Any answer at all, even an error, means it's there.
 */
@Composable
private fun rememberServerLost(): Boolean {
    val api = LocalApi.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var lost by remember(api) { mutableStateOf(false) }
    LaunchedEffect(api, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Coming back to the app starts over: a TV that just woke may not have its network yet.
            lost = false
            var missed = 0
            while (true) {
                val answered = try {
                    api.bootstrap()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    (e as? ApiException)?.status != 0
                }
                missed = if (answered) 0 else missed + 1
                if (answered) lost = false else if (missed >= 3) lost = true
                delay(if (answered) 20_000 else 5_000)
            }
        }
    }
    return lost
}

@Composable
private fun ServerLost(playing: Boolean, short: Boolean) {
    Row(
        Modifier.background(AurralColors.SurfaceHigh, RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Offline, null, Modifier.size(18.dp), tint = AurralColors.Warning)
        Text(
            when {
                short -> "Can't reach your server"
                playing -> "Can't reach your server. Playing what's already loaded."
                else -> "Can't reach your server. Trying again…"
            },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
        )
    }
}

/** These work the player from the idle screen too, rather than only waking it. */
private val MediaKeys = setOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaNext, Key.MediaPrevious, Key.MediaFastForward, Key.MediaRewind, Key.MediaStop)

/**
 * The cover, title, seek bar and buttons. The cover is laid out last and
 * takes only the height the rest leaves, so nothing is ever pushed off the
 * screen. With lyrics or the queue open the column is narrow: the title goes
 * under the cover and only play/pause, previous and next stay; the panel
 * has its own close button.
 */
@Composable
private fun Player(track: Track, panel: Panel, lyricsFocus: FocusRequester, queueFocus: FocusRequester, playFocus: FocusRequester, onPanel: (Panel) -> Unit) {
    val player = LocalPlayer.current
    val actions = rememberActions()
    val favorites = LocalApp.current.favorites
    val compact = panel != Panel.None
    val waiting by LocalApp.current.waitingForServer.collectAsState()
    val on = player.isPlaying || waiting

    // With a panel open everything in this column is centred.
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (compact) {
            Artwork(
                track.artworkUrl,
                Modifier.weight(1f, fill = false).sizeIn(maxWidth = 300.dp, maxHeight = 300.dp).aspectRatio(1f, matchHeightConstraintsFirst = true).motionIn(compact to track.key, scaleFrom = 0.9f),
                sizeHint = 300.dp,
                placeholder = Icons.Note,
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(16.dp))
            TrackTitle(track, compact = true, Modifier.motionIn(compact to track.key))
        } else {
            Row(Modifier.weight(1f, fill = false).motionIn(compact to track.key, scaleFrom = 0.96f), verticalAlignment = Alignment.CenterVertically) {
                Artwork(
                    track.artworkUrl,
                    Modifier.sizeIn(maxWidth = 340.dp, maxHeight = 340.dp).aspectRatio(1f, matchHeightConstraintsFirst = true),
                    sizeHint = 340.dp,
                    placeholder = Icons.Note,
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.width(40.dp))
                Box(Modifier.weight(1f)) { TrackTitle(track, compact = false) }
            }
        }
        Spacer(Modifier.height(if (compact) 18.dp else 32.dp))
        SeekBar()
        Spacer(Modifier.height(if (compact) 16.dp else 24.dp))

        val transport: @Composable () -> Unit = {
            ActionButton(null, Icons.Previous, { player.previous() }, focusKey = "np:prev")
            ActionButton(
                if (on) "Pause" else "Play",
                if (on) Icons.Pause else Icons.Play,
                { player.clearError(); player.toggle() },
                Modifier.focusRequester(playFocus),
                emphasized = true,
                focusKey = "np:toggle",
                primary = true,
                width = 128.dp,
            )
            ActionButton(null, Icons.Next, { player.next() }, focusKey = "np:next")
        }
        val extras: @Composable () -> Unit = {
            ActionButton(
                null,
                Icons.Shuffle,
                { player.toggleShuffle() },
                focusKey = "np:shuffle",
                tint = if (player.shuffled) AurralColors.Brand else null,
            )
            ActionButton(
                null,
                if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.RepeatOne else Icons.Repeat,
                { player.cycleRepeat() },
                focusKey = "np:repeat",
                tint = if (player.repeatMode != Player.REPEAT_MODE_OFF) AurralColors.Brand else null,
            )
            val favoriteId = actions.starIdOf(track)
            if (favoriteId != null) {
                val starred = favoriteId in favorites
                ActionButton(
                    null,
                    if (starred) Icons.Favorite else Icons.FavoriteBorder,
                    { actions.toggleFavorite(track) },
                    focusKey = "np:favorite",
                    tint = if (starred) AurralColors.Brand else null,
                )
            }
            ActionButton(null, Icons.Lyrics, { onPanel(Panel.Lyrics) }, Modifier.focusRequester(lyricsFocus), focusKey = "np:lyrics")
            ActionButton(null, Icons.Queue, { onPanel(Panel.Queue) }, Modifier.focusRequester(queueFocus), focusKey = "np:queue")
            ActionButton(null, Icons.Radio, {
                val trackId = track.libraryTrackId
                when {
                    trackId != null -> actions.radio(track.title, trackIds = listOf(trackId))
                    track.libraryArtistId != null || track.artistMbid != null ->
                        actions.radio(track.artist, artists = listOf(RadioArtist(track.libraryArtistId, track.artistMbid, track.artist)))
                    else -> actions.toast("Radio needs a song from your Library.")
                }
            }, focusKey = "np:radio")
            ActionButton(null, Icons.More, { actions.trackMenu(track) }, focusKey = "np:more")
        }

        ControlRow(
            transport = { Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { transport() } },
            extras = if (compact) null else ({ Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { extras() } }),
            // The panel takes this much of the row when it opens.
            panelInset = if (compact) 0.dp else PanelWidth + PanelGap,
        )
    }
}

private val LIBRARY_STREAM = Regex("^/library/stream/([^/?#]+)/")

@Composable
private fun TrackTitle(track: Track, compact: Boolean, modifier: Modifier = Modifier) {
    val player = LocalPlayer.current
    val align = if (compact) TextAlign.Center else TextAlign.Start
    val waiting by LocalApp.current.waitingForServer.collectAsState()
    Column(modifier, horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start) {
        Text(
            when {
                waiting -> "WAITING FOR YOUR SERVER"
                player.isBuffering -> "LOADING"
                track.isPreview -> if (player.playsWholePreview) "FULL PREVIEW" else "PREVIEW"
                player.isPlaying -> "NOW PLAYING"
                else -> "PAUSED"
            },
            style = MaterialTheme.typography.labelMedium,
            color = AurralColors.Brand,
            maxLines = 1,
            textAlign = align,
        )
        // What the TV is receiving: the file's format and bitrate, or what Aurral converts it to.
        val app = LocalApp.current
        // A song from a saved queue, radio, a playlist or a phone arrives without its
        // bitrate and bit depth; its album's track list has them.
        val albumId = track.libraryAlbumId ?: track.streamPath?.let { path -> LIBRARY_STREAM.find(path)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") } }
        val trackId = track.libraryTrackId
        val known = if ((track.bitrateKbps == null || track.bitDepth == null || track.fileName == null) && albumId != null && trackId != null) {
            query("album-quality/$albumId", staleMs = 30 * 60_000) { api -> api.albumTracks(albumId) }
                .data?.firstOrNull { it.id == trackId }?.toTrack(albumId = albumId)
        } else {
            null
        }
        val file = remember(track, known) {
            track.copy(
                bitrateKbps = track.bitrateKbps ?: known?.bitrateKbps,
                bitDepth = track.bitDepth ?: known?.bitDepth,
                sampleRateHz = track.sampleRateHz ?: known?.sampleRateHz,
                fileSizeBytes = track.fileSizeBytes ?: known?.fileSizeBytes,
                fileName = track.fileName ?: known?.fileName,
            )
        }
        val quality = remember(file) { MediaItems.qualityLabel(file, MediaItems.options(app)) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (quality != null) {
                Text(quality, style = MaterialTheme.typography.labelMedium, color = AurralColors.Subtle, maxLines = 1, textAlign = align)
            }
            // Beside the lyrics or queue there's only room for the player itself.
            if (!compact) SoundInfo(track, file)
        }
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        Text(
            track.title,
            style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            textAlign = align,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            track.artist,
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            color = AurralColors.Subtle,
            maxLines = 1,
            textAlign = align,
            overflow = TextOverflow.Ellipsis,
        )
        if (!track.album.isNullOrBlank()) {
            Text(track.album!!, style = MaterialTheme.typography.titleSmall, color = AurralColors.Tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)
        }
        val controller by app.controlledFrom.collectAsState()
        controller?.let { from ->
            Row(
                Modifier.padding(top = if (compact) 6.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (from.isPhone) Icon(Icons.Phone, null, Modifier.size(16.dp), tint = AurralColors.Subtle)
                Text(
                    "Controlled from ${from.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AurralColors.Subtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        player.error?.takeIf { !waiting }?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = AurralColors.Error, maxLines = 2, textAlign = align, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/**
 * A small "i" beside the song's format: amber when something keeps the song
 * from sounding as good as its file. OK says what, and how to fix it,
 * after what [file], the song with all that is known of its file, is.
 */
@Composable
private fun SoundInfo(track: Track, file: Track) {
    val app = LocalApp.current
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val nav = LocalNavigator.current
    val settings by app.store.settings.collectAsState()
    val path = rememberSoundPath()
    val check = remember(track, settings, path, player.currentUsesFlacCopy()) {
        soundCheck(app, track, player.currentUsesFlacCopy(), path)
    } ?: return
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = {
            menu.show(
                check.title,
                buildList {
                    if (SoundFix.App in check.fixes) add(MenuItem("Open Playback settings", Icons.Settings) { nav.push(Route.SettingsPage(PAGE_PLAYBACK)) })
                    if (SoundFix.Device in check.fixes) add(MenuItem("Open the Shield's settings", Icons.Settings) {
                        runCatching { app.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    })
                    add(MenuItem("Close", Icons.Close) {})
                },
                fileDetails(file) + listOfNotNull(app.audioOutput?.let { "Sent to Android" to it }) + check.details,
            )
        },
        modifier = Modifier.size(28.dp).onFocusChanged { focused = it.isFocused }.rememberFocus("np:sound"),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            focusedContainerColor = AurralColors.Brand,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
    ) {
        Icon(
            Icons.Info,
            contentDescription = if (check.reduced) "Sound quality: not at full quality" else "Sound quality",
            modifier = Modifier.align(Alignment.Center).size(18.dp),
            tint = when {
                focused -> AurralColors.OnBrand
                check.reduced -> AurralColors.Warning
                else -> AurralColors.Subtle
            },
        )
    }
}

/** What the device does with the sound, read again when its settings or outputs change. */
@Composable
private fun rememberSoundPath(): SoundPath {
    val app = LocalApp.current
    var path by remember { mutableStateOf(soundPath(app)) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val setting = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) { path = soundPath(app) }
        }
        val outputs = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { path = soundPath(app) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { path = soundPath(app) }
        }
        val audio = app.getSystemService(AudioManager::class.java)
        app.contentResolver.registerContentObserver(Settings.Global.getUriFor(SHIELD_SOUND_SETTING), false, setting)
        audio?.registerAudioDeviceCallback(outputs, main)
        onDispose {
            app.contentResolver.unregisterContentObserver(setting)
            audio?.unregisterAudioDeviceCallback(outputs)
        }
    }
    return path
}

/**
 * The progress bar: the part played is a wave that ripples while the song
 * plays and lies flat when it's paused, or always flat if Settings says so. Focus it, then Left and Right move a
 * marker with its time above it, while the song plays on. OK jumps there;
 * Back, leaving the bar or a few seconds without a press forgets it. With no
 * marker out, OK pauses.
 */
@Composable
private fun SeekBar() {
    val wavy = LocalApp.current.store.appearance.collectAsState().value.wavyBar
    val player = LocalPlayer.current
    val position = rememberPlaybackPosition(player)
    val duration = player.durationMs.takeIf { it > 0 } ?: player.current?.durationMs ?: 0L
    val interaction = androidx.compose.runtime.remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var target by remember(player.current?.key) { mutableStateOf<Long?>(null) }
    LaunchedEffect(target, focused) {
        if (focused) delay(10_000)
        target = null
    }
    BackHandler(enabled = target != null) { target = null }
    fun move(direction: Int, held: Boolean) {
        if (duration <= 0 || !player.canMove) return
        // Held, the presses come many times a second, in steps that cross a long mix as fast as a song.
        val step = if (held) maxOf(4_000L, duration / 60) else 10_000L
        // Short of the very end, which would skip to the next song.
        target = ((target ?: player.position()) + direction * step).coerceIn(0, (duration - 1_000).coerceAtLeast(0))
    }
    val fill by animateColorAsState(if (focused) AurralColors.BrandStrong else AurralColors.Brand, label = "seek")
    val rest by animateColorAsState(if (focused) AurralColors.Tertiary else AurralColors.Text.copy(alpha = 0.16f), label = "rest")
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    // Under the idle cover nothing here is seen, so nothing here moves.
    val covered = LocalCovered.current
    val moving = player.isPlaying && !player.isBuffering && !covered
    // While the song plays, the bar follows the clock from the last reading
    // of the player, and later readings nudge it back on course instead of
    // making it stop and start. A seek or a new song moves it straight there.
    // It is redrawn each time it has moved a quarter of a pixel, which the soft
    // edge of its thumb shows as gliding; whole pixels could be seen ticking by.
    val progress = remember { mutableFloatStateOf(fraction) }
    val barWidth = remember { floatArrayOf(0f) }
    LaunchedEffect(player.current?.key, player.jumps, moving, duration) {
        if (duration <= 0) {
            progress.floatValue = 0f
            return@LaunchedEffect
        }
        if (covered) return@LaunchedEffect
        if (!moving) {
            while (true) {
                progress.floatValue = (player.position().toFloat() / duration).coerceIn(0f, 1f)
                delay(250)
            }
        }
        var anchor = player.position().toFloat()
        var anchorAt = withFrameMillis { it }
        var readAt = anchorAt
        while (true) {
            withFrameMillis { now ->
                var estimate = anchor + (now - anchorAt)
                if (now - readAt >= 250) {
                    readAt = now
                    val actual = player.position().toFloat()
                    val off = actual - estimate
                    // Far off is a jump; a little off is eased away over the next readings.
                    estimate = if (abs(off) > 1_500f) actual else estimate + off * 0.2f
                    anchor = estimate
                    anchorAt = now
                }
                val next = (estimate / duration).coerceIn(0f, 1f)
                val width = barWidth[0]
                if (width <= 0f || abs(next - progress.floatValue) * width >= 0.25f) progress.floatValue = next
            }
        }
    }
    val wave by animateFloatAsState(if (moving && wavy) 1f else 0f, tween(600), label = "wave")
    val thick by animateFloatAsState(if (focused) 1f else 0f, tween(200), label = "focus")
    // A flat bar has nothing to ripple, and so nothing to redraw every frame; nor one under the idle cover.
    val phase = if (!wavy || covered) null else rememberInfiniteTransition(label = "ripple").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "phase",
    )

    Column(Modifier.fillMaxWidth()) {
        target?.let { SeekTime(formatDuration(it), it.toFloat() / duration) }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> { move(-1, held = event.nativeKeyEvent.repeatCount > 0); true }
                        Key.DirectionRight -> { move(1, held = event.nativeKeyEvent.repeatCount > 0); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            // Held down, it still counts once.
                            if (event.nativeKeyEvent.repeatCount == 0) {
                                val to = target
                                if (to != null) player.moveTo(to) else player.toggle()
                                target = null
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable(interactionSource = interaction),
        ) {
            val mid = size.height / 2
            val end = size.width * progress.floatValue
            val line = (3.dp + 1.dp * thick).toPx()
            val gap = 6.dp.toPx()
            // What's left to play: a flat line.
            if (end + gap < size.width) {
                drawLine(rest, Offset(end + gap, mid), Offset(size.width, mid), strokeWidth = line, cap = StrokeCap.Round)
            }
            // What's played: a wave that eases flat towards both ends.
            val played = if (wavy) line + 0.5.dp.toPx() else line
            // Short of the thumb's middle by its own round tip, which would poke out the other side.
            val stop = end - played / 2
            barWidth[0] = size.width
            val height = 3.5.dp.toPx() * wave
            if (stop > 0f && height < 0.5f) {
                // Lying flat: one line.
                drawLine(fill, Offset(0f, mid), Offset(stop, mid), strokeWidth = played, cap = StrokeCap.Round)
            } else if (stop > 0f) {
                // Drawn as joined straight lines, which the TV's graphics chip draws
                // cheaply; a stroked path was worked out on the processor every frame.
                val length = 64.dp.toPx()
                val shift = phase?.value ?: 0f
                val step = 4.dp.toPx()
                val points = ArrayList<Offset>((stop / step).toInt() + 2)
                var x = 0f
                while (true) {
                    val ease = minOf(1f, x / length, (stop - x) / (length / 2)).coerceAtLeast(0f)
                    points.add(Offset(x, mid + sin((x / length - shift) * 2f * PI.toFloat()) * height * ease))
                    if (x >= stop) break
                    x = minOf(x + step, stop)
                }
                drawPoints(points, PointMode.Polygon, fill, strokeWidth = played, cap = StrokeCap.Round)
            }
            // The thumb: a short upright bar, taller when focused.
            val thumbHeight = (11.dp + 4.dp * thick).toPx()
            drawLine(
                fill,
                Offset(end, mid - thumbHeight / 2),
                Offset(end, mid + thumbHeight / 2),
                strokeWidth = (3.5.dp + 1.dp * thick).toPx(),
                cap = StrokeCap.Round,
            )
            // Where OK would jump to.
            target?.let {
                val x = size.width * (it.toFloat() / duration)
                drawLine(AurralColors.Text, Offset(x, 0f), Offset(x, size.height), strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(position), style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle)
                Spacer(Modifier.weight(1f))
                Text(if (duration > 0) formatDuration(duration) else "--:--", style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle)
            }
            // Laid over the times and given no say in the height: its arrows come from a taller
            // font, and the cover above would shrink to make room each time the bar is focused.
            if (focused) {
                Text(
                    if (target == null) "◀ ▶" else "OK to jump · Back to cancel",
                    style = MaterialTheme.typography.bodySmall,
                    color = AurralColors.Tertiary,
                    maxLines = 1,
                    modifier = Modifier.matchParentSize().wrapContentSize(unbounded = true),
                )
            }
        }
    }
}

/** The time under the marker, in a bubble above the bar at [fraction] of its width. Takes no room of its own. */
@Composable
private fun SeekTime(time: String, fraction: Float) {
    Text(
        time,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = AurralColors.Background,
        maxLines = 1,
        modifier = Modifier
            .layout { measurable, constraints ->
                val bubble = measurable.measure(Constraints())
                layout(constraints.maxWidth, 0) {
                    val x = (constraints.maxWidth * fraction - bubble.width / 2f).toInt()
                    bubble.place(x.coerceIn(0, (constraints.maxWidth - bubble.width).coerceAtLeast(0)), -bubble.height - 4.dp.roundToPx())
                }
            }
            .background(AurralColors.Text, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 3.dp),
    )
}

/**
 * The lyrics. While [following], the list keeps the sung line in the middle.
 * Moving onto a line with the remote stops that, so the listener can read
 * ahead or back ([onBrowse]); OK on a timed line jumps the song there, follows
 * again and moves focus to the X at the top. Back, or the sync button beside the line, follows again too.
 * [entering] asks for focus on the line being sung.
 */
@Composable
private fun LyricsPanel(
    track: Track,
    following: Boolean,
    onBrowse: () -> Unit,
    onSync: () -> Unit,
    onClose: () -> Unit,
    closeFocus: FocusRequester,
    playFocus: FocusRequester,
    entering: Boolean,
    onEntered: () -> Unit,
) {
    val player = LocalPlayer.current
    // Going back to following the song shows the X at the top again; focus
    // moves there once it can take it.
    var toTop by remember { mutableStateOf(false) }
    LaunchedEffect(following, toTop) {
        if (following && toTop) {
            runCatching { closeFocus.requestFocus() }
            toTop = false
        }
    }
    BackHandler(enabled = !following) {
        toTop = true
        onSync()
    }
    val lyrics = query("lyrics/${track.key}", staleMs = 60 * 60_000) { api -> LyricsResult(api.lyrics(track)) }
    val data = lyrics.data
    // With no lines there is nowhere to go.
    LaunchedEffect(entering, data) { if (entering && data?.lyrics == null) onEntered() }
    when {
        data == null && lyrics.error != null -> EmptyView("Couldn't load lyrics")
        data == null -> Loading()
        data.lyrics == null -> EmptyView("No lyrics for this song")
        else -> {
            val lines = data.lyrics.lines
            val synced = data.lyrics.synced
            val position = rememberPlaybackPosition(player)
            val current = data.lyrics.lineAt(position)
            val state = rememberLazyListState()
            LaunchedEffect(current, following) {
                if (following && current >= 0) state.centerOn(current)
            }
            val target = remember { FocusRequester() }
            var focusedLine by remember { mutableIntStateOf(-1) }
            val enterAt = enterLine(
                entering,
                // Before the first line, that one; without times, the first in view.
                line = { if (synced) current.coerceAtLeast(0) else state.firstVisibleItemIndex },
                state, target,
                there = { focusedLine == it },
                onEntered,
            )
            // Coming back while browsing returns to the line that was in focus.
            androidx.compose.foundation.layout.BoxWithConstraints {
            // Room under the last lines, so they get to the middle too.
            val under = if (synced) maxOf(24.dp, maxHeight / 2 - 24.dp) else 24.dp
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides InTheMiddle) {
            LazyColumn(Modifier.focusRestorer(), state = state, contentPadding = PaddingValues(top = 24.dp, bottom = under), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(lines) { index, line ->
                    val start = line.start.takeIf { synced }
                    // While browsing, the line the remote is on (or its sync button) shows a
                    // small button to its right: Right, then OK, follows the song again.
                    var here by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().onFocusChanged {
                        here = it.hasFocus
                        if (it.hasFocus) focusedLine = index else if (focusedLine == index) focusedLine = -1
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            onClick = {
                                if (start != null) {
                                    player.seekTo(start)
                                    // Done choosing: the buttons beside the line go, and focus is on the X at the top.
                                    toTop = true
                                    onSync()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .then(if (index == enterAt) Modifier.focusRequester(target) else Modifier)
                                .focusProperties { left = playFocus }
                                .onFocusChanged { if (it.isFocused) onBrowse() },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                                focusedContainerColor = AurralColors.Clear,
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                            border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, AurralColors.Brand), shape = RoundedCornerShape(10.dp))),
                        ) {
                            Text(
                                line.value.ifBlank { "♪" },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                                // Each line fades as the song reaches it and moves past.
                                color = animateColorAsState(
                                    when {
                                        !synced -> AurralColors.Text
                                        index == current -> AurralColors.Text
                                        index < current -> AurralColors.Tertiary
                                        else -> AurralColors.Subtle
                                    },
                                    tween(400),
                                    label = "line",
                                ).value,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        // The line the remote is on shows sync and close beside it, so
                        // neither needs a trip to the top. They stack in a narrow column,
                        // kept on every line so text doesn't rewrap when they show, and
                        // the text reaches as near the right edge as the cover is to the
                        // left: 64 outside the panel + 12 around the text + 13 + 36 = 125 dp from
                        // the right edge, the cover's margin on the left on a 1080p TV.
                        SideButtons(start = 13.dp) {
                            if (here && synced && !following) {
                                ActionButton(null, Icons.Refresh, {
                                    // Focus goes to the X at the top, as this button goes away.
                                    toTop = true
                                    onSync()
                                }, compact = true)
                            }
                            if (here) {
                                ActionButton(null, Icons.Close, onClose, compact = true)
                            }
                        }
                    }
                }
            }
            }
            }
        }
    }
}

/** Has the line the remote is on stay in the middle, where the sung line is, so going between them moves nothing. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal object InTheMiddle : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset + size / 2 - containerSize / 2
}

/** Glides the item at [index] to the middle of the list, or as near as the list's start allows. */
internal suspend fun androidx.compose.foundation.lazy.LazyListState.centerOn(index: Int) {
    // Just opened, the list has no size yet.
    snapshotFlow { layoutInfo.viewportSize.height }.first { it > 0 }
    fun item() = layoutInfo.visibleItemsInfo.find { it.index == index }
    // How tall a line is shows only once it's on screen.
    if (item() == null) animateScrollToItem(index, -layoutInfo.viewportSize.height / 2)
    val line = item() ?: return
    val middle = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    animateScrollBy(line.offset + line.size / 2f - middle)
}

/**
 * Moves focus into a list at [line] once [entering], scrolling there first if
 * need be. Gives the line that is to have [target], or -1. The list may first
 * hand focus to the line that had it last, so this asks until it is [there].
 */
@Composable
internal fun enterLine(
    entering: Boolean,
    line: () -> Int,
    state: androidx.compose.foundation.lazy.LazyListState,
    target: FocusRequester,
    there: (Int) -> Boolean,
    onEntered: () -> Unit,
): Int {
    var at by remember { mutableIntStateOf(-1) }
    LaunchedEffect(entering) {
        if (!entering) return@LaunchedEffect
        // Settled now: the song moves on while focus is on its way.
        val goal = line()
        at = goal
        withFrameNanos {}
        if (state.layoutInfo.visibleItemsInfo.none { it.index == goal }) state.scrollToItem((goal - 3).coerceAtLeast(0))
        for (attempt in 1..10) {
            withFrameNanos {}
            runCatching { target.requestFocus() }
            if (there(goal)) break
        }
        at = -1
        onEntered()
    }
    return at
}

/**
 * Buttons stacked beside a line of a panel. They take no height of their own,
 * hanging over the lines around it rather than pushing them apart.
 */
@Composable
private fun SideButtons(start: Dp, content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(start = start)
            .width(36.dp)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                layout(placeable.width, 0) { placeable.place(0, -placeable.height / 2) }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/**
 * The queue. A song still to come has a button to move it, also in the menu
 * that holding OK on it opens: Up and Down then carry it along the queue, and OK or Back leaves it there.
 * [entering] asks for focus on the playing song, wherever the list is.
 */
@Composable
internal fun QueuePanel(
    playFocus: FocusRequester,
    place: QueuePlace,
    entering: Boolean,
    onEntered: () -> Unit,
    onClear: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val queue = player.queue
    val ids = player.entryIds
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (player.index - 1).coerceAtLeast(0))
    var moving by remember { mutableStateOf<String?>(null) }
    // Whether OK went down since the move began: its release then ends the move.
    var pressed by remember { mutableStateOf(false) }
    // The song to put focus on after a change to the queue.
    var focusId by remember { mutableStateOf<String?>(null) }
    val rowFocus = remember { FocusRequester() }
    LaunchedEffect(focusId, ids) {
        val id = focusId ?: return@LaunchedEffect
        val at = ids.indexOf(id)
        if (at < 0) return@LaunchedEffect
        withFrameNanos {}
        // Only rows on screen can take focus. The song before it stays in view too.
        if (state.layoutInfo.visibleItemsInfo.none { it.index == at }) state.scrollToItem((at - 1).coerceAtLeast(0))
        repeat(10) {
            withFrameNanos {}
            if (runCatching { rowFocus.requestFocus() }.getOrDefault(false)) {
                focusId = null
                return@LaunchedEffect
            }
        }
    }
    LaunchedEffect(entering) {
        if (!entering) return@LaunchedEffect
        focusId = ids.getOrNull(player.index)
        onEntered()
    }

    val movingAt = moving?.let(ids::indexOf) ?: -1
    // Its turn to play, or its removal from the phone, ends the move.
    LaunchedEffect(movingAt, player.index) {
        if (moving != null && movingAt <= player.index) moving = null
        if (movingAt < 0) return@LaunchedEffect
        // Keeps the song, with one more past it, on screen as it moves.
        withFrameNanos {}
        val row = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == movingAt } ?: return@LaunchedEffect state.scrollToItem(movingAt)
        val over = row.offset + 2 * row.size - state.layoutInfo.viewportEndOffset
        val under = row.offset - row.size - state.layoutInfo.viewportStartOffset
        if (over > 0) state.animateScrollBy(over.toFloat()) else if (under < 0) state.animateScrollBy(under.toFloat())
    }
    BackHandler(enabled = moving != null) { moving = null }

    LazyColumn(state = state, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        itemsIndexed(queue, key = { index, _ -> ids.getOrNull(index) ?: index }) { index, track ->
            val id = ids.getOrNull(index)
            val held = id != null && id == moving
            val movable = index > player.index && queue.size - player.index > 2
            // As with the lyrics, the song the remote is on has the buttons from the top beside
            // it, so neither needs a trip up a long queue. X comes first: Right lands on it.
            var here by remember { mutableStateOf(false) }
            val own = remember { FocusRequester() }
            Row(Modifier.fillMaxWidth().onFocusChanged { here = it.hasFocus; if (it.hasFocus) place.row = own }, verticalAlignment = Alignment.CenterVertically) {
                TrackRow(
                    track,
                    onClick = { player.skipTo(index) },
                    onLongClick = {
                        if (index != player.index) {
                            menu.show(track.title, buildList {
                                add(MenuItem("Play now", Icons.Play) { player.skipTo(index) })
                                if (index > player.index) {
                                    if (index > player.index + 1) add(MenuItem("Play next", Icons.PlayNext) {
                                        player.move(index, player.index + 1)
                                        focusId = id
                                    })
                                    if (movable) add(MenuItem("Move", Icons.Sort) {
                                        pressed = false
                                        moving = id
                                    })
                                }
                                add(MenuItem("Remove from queue", Icons.Close) {
                                    focusId = ids.getOrNull(index + 1) ?: ids.getOrNull(index - 1)
                                    player.removeAt(index)
                                })
                            })
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusProperties { left = playFocus }
                        .focusRequester(own)
                        .then(if (id != null && id == focusId) Modifier.focusRequester(rowFocus) else Modifier)
                        .onPreviewKeyEvent { event ->
                            if (!held) return@onPreviewKeyEvent false
                            val down = event.type == KeyEventType.KeyDown
                            when (event.key) {
                                Key.DirectionUp -> { if (down) player.move(index, index - 1); true }
                                Key.DirectionDown -> { if (down) player.move(index, index + 1); true }
                                Key.DirectionLeft, Key.DirectionRight -> true
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                    if (down) pressed = true else if (pressed) moving = null
                                    true
                                }
                                else -> false
                            }
                        }
                        .then(if (index < player.index) Modifier.alpha(0.5f) else Modifier),
                    focusKey = "np:q:${id ?: index}",
                    status = if (held) "▲ ▼ to move, OK to drop" else if (index == player.index) "Playing" else null,
                )
                // A song being moved needs the width for its hint.
                if (!held) SideButtons(start = 8.dp) {
                    if (here) {
                        ActionButton(null, Icons.Close, onClose, compact = true)
                        if (onClear != null) ActionButton(null, Icons.Delete, onClear, compact = true)
                    }
                }
                // Its width is kept, so a row doesn't change size as the remote comes to it.
                if (!held && queue.size - player.index > 2) Box(Modifier.padding(start = 6.dp).width(36.dp)) {
                    if (here && movable) ActionButton(null, Icons.Sort, {
                        // This button goes away, so the song takes focus first.
                        own.requestFocus()
                        pressed = false
                        moving = id
                    }, compact = true)
                }
            }
        }
    }
}

/** Lyrics or the queue, under its name and a button that closes it. Opening it moves focus to that button. */
@Composable
private fun PanelFrame(
    title: String,
    onClose: () -> Unit,
    playFocus: FocusRequester,
    modifier: Modifier = Modifier,
    showClose: Boolean = true,
    enterAtClose: Boolean = false,
    /** Hides the header's buttons while focus is in the content. */
    hideWhileBrowsing: Boolean = false,
    /** Empties the queue after the playing song; asks first. */
    onClear: (() -> Unit)? = null,
    /** Takes Down from the header, when set, in place of going to the nearest item. */
    onDown: (() -> Unit)? = null,
    /** Where Right from the player comes back to; without it, that is whatever is nearest. */
    place: QueuePlace? = null,
    /** Given the X at the top, and what asks to clear the queue when there is something to clear. */
    content: @Composable (closeFocus: FocusRequester, clear: (() -> Unit)?) -> Unit,
) {
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { closeFocus.requestFocus() }
    }
    val menu = LocalMenu.current
    val player = LocalPlayer.current
    val clearFocus = remember { FocusRequester() }
    val upcoming = player.queue.size - 1 - player.index
    val canClear = onClear != null && upcoming > 0
    // Clear goes away with the songs, so focus moves off it first.
    var clearing by remember { mutableStateOf(false) }
    LaunchedEffect(clearing) {
        if (!clearing) return@LaunchedEffect
        // The X may have been hidden until now, so it can take a frame or two.
        for (attempt in 1..10) {
            withFrameNanos {}
            if (runCatching { closeFocus.requestFocus() }.getOrDefault(false)) break
        }
        onClear?.invoke()
        clearing = false
    }
    var browsing by remember { mutableStateOf(false) }
    val showButtons = showClose && (!hideWhileBrowsing || !browsing || clearing)
    val askToClear = {
        menu.show(if (upcoming == 1) "Clear the song up next?" else "Clear the $upcoming songs up next?", listOf(
            MenuItem("Clear", Icons.Close) { clearing = true },
            MenuItem("Cancel", null) {},
        ))
    }
    Column(
        modifier
            .focusProperties { onEnter = {
                if (requestedFocusDirection == FocusDirection.Right) {
                    val row = place?.row
                    if (enterAtClose || place != null && row == null) {
                        if (closeFocus.requestFocus()) cancelFocusChange()
                    } else if (row != null) {
                        // That song may have left the queue meanwhile; then the playing one will do.
                        if (!runCatching { row.requestFocus() }.getOrDefault(false)) onDown?.invoke()
                        cancelFocusChange()
                    }
                }
            } }
            .focusGroup(),
    ) {
        Row(
            Modifier
                .onPreviewKeyEvent { event ->
                    if (onDown == null || event.type != KeyEventType.KeyDown || event.key != Key.DirectionDown) return@onPreviewKeyEvent false
                    onDown()
                    true
                }
                .onFocusChanged { if (it.hasFocus) place?.row = null }
                .fillMaxWidth()
                .padding(start = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (canClear) {
                ActionButton(
                    "Clear",
                    null,
                    askToClear,
                    Modifier
                        .padding(end = 10.dp)
                        .focusRequester(clearFocus)
                        .focusProperties { left = playFocus; canFocus = showButtons }
                        .alpha(if (showButtons) 1f else 0f),
                    compact = true,
                )
            }
            // Hidden rather than removed, so the header keeps its height.
            ActionButton(
                null,
                Icons.Close,
                onClose,
                Modifier
                    .focusRequester(closeFocus)
                    .focusProperties { left = if (canClear) clearFocus else playFocus; canFocus = showButtons }
                    .alpha(if (showButtons) 1f else 0f),
                compact = true,
            )
        }
        Box(Modifier.weight(1f).onFocusChanged { browsing = it.hasFocus }) { content(closeFocus, if (canClear) askToClear else null) }
    }
}

private val PanelWidth = 440.dp
private val PanelGap = 32.dp

/**
 * Previous, play and next always sit in one place: centred in the column
 * the player keeps when a panel is open (the width less [panelInset]), so
 * opening or closing a panel doesn't move them. The other buttons follow
 * after them, or on a line of their own if there isn't room.
 */
@Composable
private fun ControlRow(transport: @Composable () -> Unit, extras: (@Composable () -> Unit)?, panelInset: Dp) {
    Layout(
        content = {
            transport()
            extras?.invoke()
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val main = measurables[0].measure(loose)
        val rest = measurables.getOrNull(1)?.measure(loose)
        val width = constraints.maxWidth
        val column = (width - panelInset.roundToPx()).coerceIn(main.width, width)
        val mainX = (column - main.width) / 2
        val gap = 40.dp.roundToPx()
        val lineGap = 12.dp.roundToPx()
        val sameLine = rest == null || mainX + main.width + gap + rest.width <= width
        val height = when {
            rest == null -> main.height
            sameLine -> maxOf(main.height, rest.height)
            else -> main.height + lineGap + rest.height
        }
        layout(width, height) {
            main.place(mainX, if (sameLine) (height - main.height) / 2 else 0)
            if (rest != null) {
                // Mirror the transport's left margin on the right; the space in between grows instead.
                if (sameLine) rest.place(maxOf(mainX + main.width + gap, width - mainX - rest.width), (height - rest.height) / 2)
                else rest.place(mainX.coerceAtMost((width - rest.width).coerceAtLeast(0)), main.height + lineGap)
            }
        }
    }
}

/** Set while the idle cover hides the player, so what's under it can keep still. */
private val LocalCovered = androidx.compose.runtime.compositionLocalOf { false }

/** Keeps the TV from dimming or starting its screensaver while [on]. One place decides for the whole screen: the last to say so wins. */
@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}
