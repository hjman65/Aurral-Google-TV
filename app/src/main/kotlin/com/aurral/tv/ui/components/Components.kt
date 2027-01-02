@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)

package com.aurral.tv.ui.components

import androidx.compose.runtime.compositionLocalOf
import androidx.tv.material3.TabDefaults
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.aurral.tv.core.Track
import com.aurral.tv.core.formatDuration
import com.aurral.tv.playback.artworkUrl
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalPlayer

/** Horizontal room the screens keep from the TV's edges. */
val ScreenPadding = 48.dp

/** The side menu's strip when it is closed; screens start this far in. */
val RailWidth = 80.dp

private val ArtworkBackground get() = Brush.linearGradient(listOf(AurralColors.SurfaceHigh, AurralColors.Surface))

/** Artwork that falls back to an icon on a dark gradient while it loads or when there is none. */
@Composable
fun Artwork(
    url: String?,
    modifier: Modifier = Modifier,
    sizeHint: Dp = 200.dp,
    placeholder: ImageVector = Icons.Album,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    val api = LocalApi.current
    val px = with(LocalDensity.current) { sizeHint.roundToPx() }
    Box(
        modifier
            .clip(shape)
            .background(ArtworkBackground),
        contentAlignment = Alignment.Center,
    ) {
        Icon(placeholder, contentDescription = null, tint = AurralColors.Tertiary, modifier = Modifier.fillMaxSize(0.34f))
        val resolved = remember(url, px) { artworkUrl(api, url, px) }
        if (resolved != null) {
            AsyncImage(
                model = resolved,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun cardBorder(shape: Shape) = ClickableSurfaceDefaults.border(
    focusedBorder = Border(BorderStroke(3.dp, AurralColors.Brand), inset = 0.dp, shape = shape),
)

/** A square (or round, for artists) card with a title and subtitle under it. */
@Composable
fun MediaCard(
    title: String,
    subtitle: String?,
    artwork: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 180.dp,
    round: Boolean = false,
    placeholder: ImageVector = if (round) Icons.Person else Icons.Album,
    focusKey: String? = null,
    primary: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = if (round) CircleShape else RoundedCornerShape(12.dp)
    // An unspecified width fills the space given, such as a grid cell.
    val fill = width == Dp.Unspecified
    Column(if (fill) modifier.fillMaxWidth() else modifier.width(width)) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .then(if (fill) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier.size(width))
                .then(if (focusKey != null) Modifier.rememberFocus(focusKey, primary) else Modifier),
            shape = ClickableSurfaceDefaults.shape(shape),
            colors = ClickableSurfaceDefaults.colors(containerColor = AurralColors.Surface, focusedContainerColor = AurralColors.Surface),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            border = cardBorder(shape),
            interactionSource = interaction,
        ) {
            Artwork(artwork, Modifier.fillMaxSize(), sizeHint = if (fill) 220.dp else width, placeholder = placeholder, shape = shape)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = if (focused) AurralColors.Text else AurralColors.Text.copy(alpha = 0.92f),
            maxLines = 1,
            overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
            textAlign = if (round) androidx.compose.ui.text.style.TextAlign.Center else null,
            modifier = Modifier.fillMaxWidth().then(if (focused) Modifier.basicMarquee() else Modifier),
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = AurralColors.Subtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (round) androidx.compose.ui.text.style.TextAlign.Center else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** A wide card for an action, such as resuming a queue or starting radio. */
@Composable
fun ActionCard(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    artwork: String? = null,
    focusKey: String? = null,
    primary: Boolean = false,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick,
        modifier = modifier
            .width(340.dp)
            .height(112.dp)
            .then(if (focusKey != null) Modifier.rememberFocus(focusKey, primary) else Modifier),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AurralColors.Clear,
            focusedContainerColor = AurralColors.Clear,
            contentColor = AurralColors.Text,
            focusedContentColor = AurralColors.Text,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        border = cardBorder(shape),
    ) {
        Row(Modifier.fillMaxSize().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)).background(AurralColors.Brand.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                if (artwork != null) {
                    Artwork(artwork, Modifier.fillMaxSize(), sizeHint = 84.dp, shape = RoundedCornerShape(10.dp))
                } else {
                    Icon(icon, null, tint = AurralColors.Brand, modifier = Modifier.size(40.dp))
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * A titled row of cards. Up and down land on the card directly above or below;
 * the screen's focus memory, not the row, brings Back to the card last opened.
 */
@Composable
fun Shelf(title: String, modifier: Modifier = Modifier, above: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    // Coming into a shelf from above or below lands on its first card, not on
    // whichever card happens to sit nearest; coming back lands where you were.
    val first = remember { FocusRequester() }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    StayAtStart(state)
    Column(modifier.fillMaxWidth().keepHeadingInView()) {
        // Such as a page title that belongs with its first shelf.
        above?.invoke()
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = ScreenPadding, bottom = 4.dp),
        )
        val row: @Composable () -> Unit = {
            LazyRow(
                modifier = Modifier.fillMaxWidth().focusRestorer(first),
                state = state,
                contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                content = { FirstItemScope(this, first).content() },
            )
        }
        // On a page that keeps still while its buttons take focus, cards still scroll as usual.
        val rowScrolling = LocalRowScrolling.current
        if (rowScrolling != null) CompositionLocalProvider(LocalBringIntoViewSpec provides rowScrolling, content = row) else row()
    }
}

/**
 * Keeps a row that is at its start there when something arrives in front, such
 * as an album just played. A list holds on to the item it showed first, which
 * would leave the new one out of sight to the left.
 */
@Composable
private fun StayAtStart(state: androidx.compose.foundation.lazy.LazyListState) {
    androidx.compose.runtime.LaunchedEffect(state) {
        var start: Any? = null
        androidx.compose.runtime.snapshotFlow { state.layoutInfo.visibleItemsInfo }.collect { shown ->
            val first = shown.firstOrNull() ?: return@collect
            val before = shown.find { it.key == start }
            when {
                first.index == 0 && first.offset == 0 -> start = first.key
                // What was first is still in its place, but no longer the first.
                before != null && before.index > 0 && before.offset == 0 -> state.scrollToItem(0)
                else -> start = null
            }
        }
    }
}

/**
 * Brings the whole of what this modifies on screen when focus comes into it, so
 * a section's heading never sits cut off above the card or song in focus. It
 * runs just after the list's own scrolling to the focused item.
 */
@Composable
fun Modifier.keepHeadingInView(): Modifier {
    val keep = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    return this
        .bringIntoViewRequester(keep)
        .onFocusChanged { if (it.hasFocus) scope.launch { delay(60); keep.bringIntoView() } }
}

/**
 * The first row under a section's [title], kept together with it: focus on the
 * row brings the title on screen too. Later rows pass null and show only [content].
 */
@Composable
fun UnderHeading(title: String?, content: @Composable () -> Unit) {
    if (title == null) return content()
    Column(Modifier.fillMaxWidth().keepHeadingInView()) {
        SectionTitle(title, Modifier.padding(horizontal = ScreenPadding))
        content()
    }
}

/** Passes a shelf's items through, wrapping the very first in a group [first] can focus. */
private class FirstItemScope(private val scope: LazyListScope, private val first: FocusRequester) : LazyListScope by scope {
    private var claimed = false

    private fun claim(): Boolean = !claimed.also { claimed = true }

    // Every item is in a box, first or not: a card that got one only while it was
    // first would be made anew, and lose focus, when another arrived before it.
    private fun place(isFirst: Boolean): Modifier = if (isFirst) Modifier.focusRequester(first).focusGroup() else Modifier

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val place = place(claim())
        scope.item(key, contentType) { Box(place) { content() } }
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        val firstPlace = place(count > 0 && claim())
        scope.items(count, key, contentType) { index ->
            Box(if (index == 0) firstPlace else Modifier) { itemContent(index) }
        }
    }
}

/** A pill button: grey at rest, Aurral's lime when focused. */
@Composable
fun ActionButton(
    label: String?,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    enabled: Boolean = true,
    focusKey: String? = null,
    primary: Boolean = false,
    tint: Color? = null,
    compact: Boolean = LocalCompactButtons.current,
    // Smaller still, for options that should stay in the background.
    small: Boolean = false,
    // A fixed width, so a label that changes (Play, Pause) doesn't move what is beside it.
    width: Dp? = null,
) {
    val shape = RoundedCornerShape(50)
    val height = if (small) 28.dp else if (compact) 36.dp else 48.dp
    var focused by remember { mutableStateOf(false) }
    // A brief nudge forward on press, so a click is felt even when nothing else moves.
    val pulse = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Surface(
        onClick = {
            scope.launch {
                pulse.animateTo(1.12f, tween(90, easing = FastOutSlowInEasing))
                pulse.animateTo(1f, tween(160, easing = FastOutSlowInEasing))
            }
            onClick()
        },
        enabled = enabled,
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .height(height)
            .onFocusChanged { focused = it.isFocused }
            .then(if (focusKey != null) Modifier.rememberFocus(focusKey, primary) else Modifier),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (emphasized) AurralColors.Brand.copy(alpha = 0.22f) else AurralColors.SurfaceHigh,
            contentColor = if (emphasized) AurralColors.BrandStrong else AurralColors.Text,
            focusedContainerColor = AurralColors.Brand,
            focusedContentColor = AurralColors.OnBrand,
            disabledContainerColor = AurralColors.Surface,
            disabledContentColor = AurralColors.Tertiary,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Row(
            Modifier
                .then(if (width != null) Modifier.fillMaxWidth() else Modifier)
                .padding(horizontal = if (label == null || small) 12.dp else if (compact) 16.dp else 22.dp)
                .height(height)
                .graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (small) 6.dp else if (compact) 8.dp else 10.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = label,
                    modifier = Modifier.size(if (small) 14.dp else if (compact) 18.dp else 24.dp),
                    // A lit icon would vanish on a focused button of the same color.
                    tint = tint?.takeUnless { focused } ?: androidx.tv.material3.LocalContentColor.current,
                )
            }
            if (label != null) {
                Text(
                    label,
                    style = if (small) MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp) else if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

/** One song in a list: number or cover, title and artist, length, and a heart when starred. */
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    showArtwork: Boolean = number == null,
    showAlbum: Boolean = false,
    focusKey: String? = null,
    primary: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    status: String? = null,
    /** The date it was added, in a playlist. */
    added: String? = null,
) {
    val player = LocalPlayer.current
    val favorites = LocalApp.current.favorites
    val playing = player.current?.key == track.key
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Surface(
        // On the song already playing, OK pauses or resumes it rather than starting it over.
        onClick = if (playing) ({ player.toggle() }) else onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .then(if (focusKey != null) Modifier.rememberFocus(focusKey, primary) else Modifier),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AurralColors.Text,
            focusedContainerColor = AurralColors.Clear,
            focusedContentColor = AurralColors.Text,
        ),
        // No growth on focus: it nudged the row's contents sideways.
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, AurralColors.Brand), shape = shape)),
        interactionSource = interaction,
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                showArtwork -> Artwork(track.artworkUrl, Modifier.size(44.dp), sizeHint = 44.dp, placeholder = Icons.Note, shape = RoundedCornerShape(6.dp))
                // Numbers and icons share one centred slot, so they line up.
                playing -> Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                    when {
                        // Focused, it shows what OK will do; otherwise that this song is on.
                        focused -> Icon(if (player.isPlaying) Icons.Pause else Icons.Play, if (player.isPlaying) "Pause" else "Play", tint = AurralColors.Brand, modifier = Modifier.size(22.dp))
                        else -> Icon(Icons.Equalizer, "Playing", tint = if (player.isPlaying) AurralColors.Brand else AurralColors.Subtle, modifier = Modifier.size(20.dp))
                    }
                }
                else -> Text(
                    number?.toString() ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AurralColors.Subtle,
                    modifier = Modifier.width(36.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (playing) AurralColors.Brand else if (track.isPlayable) AurralColors.Text else AurralColors.Tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (focused) Modifier.basicMarquee() else Modifier,
                )
                val secondLine = listOfNotNull(track.artist, track.album.takeIf { showAlbum }).joinToString(" · ")
                Text(secondLine, style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (status != null) {
                Text(status, style = MaterialTheme.typography.labelMedium, color = AurralColors.Warning, modifier = Modifier.padding(horizontal = 12.dp))
            } else if (track.isPreview && track.isPlayable) {
                Text("Preview", style = MaterialTheme.typography.labelMedium, color = AurralColors.Tertiary, modifier = Modifier.padding(horizontal = 12.dp))
            }
            if (added != null) {
                Text(added, style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp))
            }
            if (track in favorites) {
                Icon(Icons.Favorite, "Favorite", tint = AurralColors.Brand, modifier = Modifier.padding(horizontal = 8.dp).size(18.dp))
            }
            Text(
                formatDuration(track.durationMs).takeIf { track.durationMs != null } ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = AurralColors.Subtle,
                modifier = Modifier.width(56.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(top = 18.dp, bottom = 6.dp))
}

/** Space above a screen's title: little, to leave the room to what's below. */
val TitleTop = 18.dp

/** A screen's name, centred at the top. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 2.dp),
    )
}

/** Tab text that stays readable on the tab showing while focus is elsewhere: the default is black on dark. */
@Composable
fun tabColors() = TabDefaults.pillIndicatorTabColors(selectedContentColor = AurralColors.Text)

/** Whether the buttons here are the smaller kind unless they say otherwise, as where many share a line. */
val LocalCompactButtons = compositionLocalOf { false }
