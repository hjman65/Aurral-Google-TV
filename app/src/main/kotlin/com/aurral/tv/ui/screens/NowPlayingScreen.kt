package com.aurral.tv.ui.screens

import androidx.compose.ui.focus.onFocusChanged
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.Layout
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.Lyrics
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.Track
import com.aurral.tv.core.formatDuration
import com.aurral.tv.core.lineAt
import com.aurral.tv.data.query
import com.aurral.tv.playback.rememberPlaybackPosition
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.Artwork
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.TrackRow
import com.aurral.tv.ui.rememberActions

private enum class Panel { None, Lyrics, Queue }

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

    Box(Modifier.fillMaxSize().background(AurralColors.Background)) {
        // The cover, faded far back, tints the whole screen.
        Artwork(track.artworkUrl, Modifier.fillMaxSize().alpha(0.18f), sizeHint = 256.dp, placeholder = Icons.Note, shape = RoundedCornerShape(0.dp))
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(listOf(AurralColors.Background.copy(alpha = 0.55f), AurralColors.Background.copy(alpha = 0.92f))),
            ),
        )
        Row(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 40.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Player(track, panel, lyricsFocus, queueFocus, onPanel = { panel = it })
            }
            if (panel != Panel.None) {
                Spacer(Modifier.width(PanelGap))
                PanelFrame(
                    if (panel == Panel.Lyrics) "Lyrics" else "Queue",
                    onClose = close,
                    modifier = Modifier.width(PanelWidth).fillMaxHeight(),
                ) { closeFocus ->
                    when (panel) {
                        Panel.Lyrics -> LyricsPanel(track, lyricsFollow, { lyricsFollow = false }, { lyricsFollow = true }, closeFocus)
                        Panel.Queue -> QueuePanel()
                        Panel.None -> Unit
                    }
                }
            }
        }
    }
}

/**
 * The cover, title, seek bar and buttons. The cover is laid out last and
 * takes only the height the rest leaves, so nothing is ever pushed off the
 * screen. With lyrics or the queue open the column is narrow: the title goes
 * under the cover and only play/pause, previous and next stay; the panel
 * has its own close button.
 */
@Composable
private fun Player(track: Track, panel: Panel, lyricsFocus: FocusRequester, queueFocus: FocusRequester, onPanel: (Panel) -> Unit) {
    val player = LocalPlayer.current
    val actions = rememberActions()
    val favorites = LocalApp.current.favorites
    val compact = panel != Panel.None

    // With a panel open everything in this column is centred.
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (compact) {
            Artwork(
                track.artworkUrl,
                Modifier.weight(1f, fill = false).sizeIn(maxWidth = 300.dp, maxHeight = 300.dp).aspectRatio(1f, matchHeightConstraintsFirst = true),
                sizeHint = 300.dp,
                placeholder = Icons.Note,
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(16.dp))
            TrackTitle(track, compact = true)
        } else {
            Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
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
                if (player.isPlaying) "Pause" else "Play",
                if (player.isPlaying) Icons.Pause else Icons.Play,
                { player.clearError(); player.toggle() },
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
            val favoriteId = track.favoriteId
            if (favoriteId != null) {
                val starred = favoriteId in favorites
                ActionButton(
                    null,
                    if (starred) Icons.Favorite else Icons.FavoriteBorder,
                    { actions.toggleFavorite(favoriteId, track.title) },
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
            ActionButton(null, Icons.Album, { actions.trackMenu(track) }, focusKey = "np:more")
        }

        ControlRow(
            transport = { Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { transport() } },
            extras = if (compact) null else ({ Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { extras() } }),
            // The panel takes this much of the row when it opens.
            panelInset = if (compact) 0.dp else PanelWidth + PanelGap,
        )
    }
}

@Composable
private fun TrackTitle(track: Track, compact: Boolean) {
    val player = LocalPlayer.current
    val align = if (compact) TextAlign.Center else TextAlign.Start
    Column(horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start) {
        Text(
            when {
                player.isBuffering -> "LOADING"
                track.isPreview -> "PREVIEW"
                player.isPlaying -> "NOW PLAYING"
                else -> "PAUSED"
            },
            style = MaterialTheme.typography.labelMedium,
            color = AurralColors.Brand,
            maxLines = 1,
            textAlign = align,
        )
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
        player.error?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = AurralColors.Error, maxLines = 2, textAlign = align, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** The progress bar. Focus it, then Left and Right skip ten seconds and OK pauses. */
@Composable
private fun SeekBar() {
    val player = LocalPlayer.current
    val position = rememberPlaybackPosition(player)
    val duration = player.durationMs.takeIf { it > 0 } ?: player.current?.durationMs ?: 0L
    val interaction = androidx.compose.runtime.remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fill by animateColorAsState(if (focused) AurralColors.BrandStrong else AurralColors.Brand, label = "seek")
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (focused) 14.dp else 8.dp)
                .border(if (focused) 2.dp else 0.dp, if (focused) AurralColors.Brand else Color.Transparent, RoundedCornerShape(50))
                .background(AurralColors.SurfaceHigh, RoundedCornerShape(50))
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> { player.seekBy(-10_000); true }
                        Key.DirectionRight -> { player.seekBy(10_000); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { player.toggle(); true }
                        else -> false
                    }
                }
                .focusable(interactionSource = interaction),
        ) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(fill, RoundedCornerShape(50)))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(formatDuration(position), style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle)
            Spacer(Modifier.weight(1f))
            if (focused) {
                Text("◀ ▶ skip 10 seconds", style = MaterialTheme.typography.bodySmall, color = AurralColors.Tertiary)
                Spacer(Modifier.weight(1f))
            }
            Text(if (duration > 0) formatDuration(duration) else "--:--", style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle)
        }
    }
}

/**
 * The lyrics. While [following], the list keeps the sung line in view.
 * Moving onto a line with the remote stops that, so the listener can read
 * ahead or back ([onBrowse]); OK on a timed line jumps the song there and
 * follows again. Back, or the sync button beside the line, follows again too.
 */
@Composable
private fun LyricsPanel(track: Track, following: Boolean, onBrowse: () -> Unit, onSync: () -> Unit, closeFocus: FocusRequester) {
    val player = LocalPlayer.current
    // A TV dims and starts its screensaver when no key is pressed; lyrics are
    // meant to be read, so the screen stays on while they show.
    val keepOn = LocalApp.current.store.settings.collectAsState().value.keepScreenOnWithLyrics
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = !following) {
        runCatching { closeFocus.requestFocus() }
        onSync()
    }
    val lyrics = query("lyrics/${track.key}", staleMs = 60 * 60_000) { api -> LyricsResult(api.lyrics(track)) }
    val data = lyrics.data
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
                if (following && current >= 0) state.animateScrollToItem((current - 3).coerceAtLeast(0))
            }
            LazyColumn(state = state, contentPadding = PaddingValues(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(lines) { index, line ->
                    val start = line.start.takeIf { synced }
                    // While browsing, the line the remote is on (or its sync button) shows a
                    // small button to its right: Right, then OK, follows the song again.
                    var here by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().onFocusChanged { here = it.hasFocus }, verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = {
                            if (start != null) {
                                player.seekTo(start)
                                onSync()
                            }
                        },
                        modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) onBrowse() },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            focusedContainerColor = AurralColors.SurfaceHigh,
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    ) {
                        Text(
                            line.value.ifBlank { "♪" },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                !synced -> AurralColors.Text
                                index == current -> AurralColors.Text
                                index < current -> AurralColors.Tertiary
                                else -> AurralColors.Subtle
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    // The space is kept on every line so text doesn't rewrap when it shows.
                    Box(Modifier.padding(start = 6.dp).width(44.dp), contentAlignment = Alignment.Center) {
                        if (here && synced && !following) {
                            ActionButton(null, Icons.Refresh, {
                                // Focus goes to the X, as this button goes away.
                                runCatching { closeFocus.requestFocus() }
                                onSync()
                            }, compact = true)
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuePanel() {
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val queue = player.queue
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (player.index - 1).coerceAtLeast(0))
    Column {
        LazyColumn(state = state, contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(queue, key = { index, track -> "$index:${track.key}" }) { index, track ->
                TrackRow(
                    track,
                    onClick = { player.skipTo(index) },
                    onLongClick = {
                        if (index != player.index) {
                            menu.show(track.title, listOf(
                                MenuItem("Play now", Icons.Play) { player.skipTo(index) },
                                MenuItem("Remove from queue", Icons.Close) { player.removeAt(index) },
                            ))
                        }
                    },
                    modifier = if (index < player.index) Modifier.alpha(0.5f) else Modifier,
                    focusKey = "np:q:$index",
                    status = if (index == player.index) "Playing" else null,
                )
            }
        }
    }
}

/** Lyrics or the queue, under its name and a button that closes it. Opening it moves focus to that button. */
@Composable
private fun PanelFrame(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    action: @Composable (closeFocus: FocusRequester) -> Unit = {},
    content: @Composable (closeFocus: FocusRequester) -> Unit,
) {
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { closeFocus.requestFocus() }
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            action(closeFocus)
            Spacer(Modifier.width(10.dp))
            ActionButton(null, Icons.Close, onClose, Modifier.focusRequester(closeFocus), compact = true)
        }
        Box(Modifier.weight(1f)) { content(closeFocus) }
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
                if (sameLine) rest.place(mainX + main.width + gap, (height - rest.height) / 2)
                else rest.place(mainX.coerceAtMost((width - rest.width).coerceAtLeast(0)), main.height + lineGap)
            }
        }
    }
}
