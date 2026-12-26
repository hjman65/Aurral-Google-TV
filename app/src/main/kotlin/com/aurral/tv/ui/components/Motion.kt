package com.aurral.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How long things take to arrive on screen. */
const val MotionMs = 240

/**
 * Fades this in, sliding it [offset] sideways into place, each time [key]
 * changes. It only moves pixels: layout and focus are where they end up
 * from the first frame, so nothing jumps and the remote works at once.
 */
@Composable
fun Modifier.motionIn(key: Any?, offset: Dp = 0.dp, scaleFrom: Float = 1f, durationMs: Int = MotionMs): Modifier {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing)) }
    val px = with(LocalDensity.current) { offset.toPx() }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationX = (1f - p) * px
        val scale = scaleFrom + (1f - scaleFrom) * p
        scaleX = scale
        scaleY = scale
    }
}

/** [content] arriving with [motionIn] each time [key] changes. */
@Composable
fun MotionIn(key: Any?, modifier: Modifier = Modifier, offset: Dp = 0.dp, content: @Composable () -> Unit) {
    Box(modifier.motionIn(key, offset)) { content() }
}

/**
 * Scrolling for a page with buttons over a list, such as an album: an item that is
 * already wholly on screen doesn't scroll the page. Android TV's usual rule moves
 * every focused item to a third of the way down, which bounced the page as focus
 * went along the header's buttons.
 */
@OptIn(ExperimentalFoundationApi::class)
private object StillWhenVisible : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailing = offset + size
        if (offset >= 0f && trailing <= containerSize) return 0f
        if (size >= containerSize) return offset
        // Otherwise just far enough to bring it on, with some room past it to see what's next.
        val margin = containerSize * 0.15f
        return if (offset < 0f) offset - margin else trailing - containerSize + margin
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StillWhenVisibleScrolling(content: @Composable () -> Unit) {
    // Rows of cards inside keep the scrolling they had: see [Shelf].
    val outer = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides StillWhenVisible, LocalRowScrolling provides outer, content = content)
}

/** The scrolling a page had before [StillWhenVisibleScrolling], for the rows of cards inside it. */
@OptIn(ExperimentalFoundationApi::class)
val LocalRowScrolling = androidx.compose.runtime.staticCompositionLocalOf<BringIntoViewSpec?> { null }

/**
 * Scrolling for a page of sections, such as an artist's: the section focus moves
 * into rises to just under the top of the screen, heading and all, rather than
 * stopping wherever it first fits. Each section is marked with [wholeSection];
 * the page's first section can't rise past the top, so it sits where it starts.
 */
@OptIn(ExperimentalFoundationApi::class)
private object SectionAtTop : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - containerSize * SectionTopGap
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SectionAtTopScrolling(content: @Composable () -> Unit) {
    // Rows of cards inside keep the scrolling they had: see [Shelf].
    val outer = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides SectionAtTop, LocalRowScrolling provides outer, content = content)
}

/**
 * Turns a request from anything inside to come on screen, such as a focused
 * card or button, into one for the whole of this section, so the page moves
 * by sections under [SectionAtTopScrolling].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.wholeSection(): Modifier {
    val bounds = remember { floatArrayOf(0f, 0f) }
    val responder = remember {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect) = Rect(0f, 0f, bounds[0], bounds[1])
            override suspend fun bringChildIntoView(localRect: () -> Rect?) = Unit
        }
    }
    return onSizeChanged { bounds[0] = it.width.toFloat(); bounds[1] = it.height.toFloat() }.bringIntoViewResponder(responder)
}

/** How far below the top of the screen a section stops under [SectionAtTopScrolling], as a share of the list's height. */
private const val SectionTopGap = 0.05f

/**
 * Fades the list out in the strip above the section in focus, so the bottom of
 * the section before it doesn't peek out over the heading. The list is erased
 * there rather than painted over, so whatever is behind the page, such as the
 * playing cover's colors, shows through. Only once the list has scrolled, so a
 * page title at the very top stays as it is and the page needs no extra layer.
 */
fun Modifier.coverAboveSection(state: LazyListState): Modifier = this
    .graphicsLayer { compositingStrategy = if (state.canScrollBackward) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        if (!state.canScrollBackward) return@drawWithContent
        val gap = size.height * SectionTopGap
        drawRect(
            Brush.verticalGradient(0f to Color.Black, 0.7f to Color.Black, 1f to Color.Transparent, endY = gap),
            size = Size(size.width, gap),
            blendMode = BlendMode.DstOut,
        )
    }

/**
 * Fades what this draws out over its top [height] while [active], so a list
 * scrolled under the top of its space melts away instead of stopping at a hard
 * line. Like [coverAboveSection] it erases rather than paints, so the page's
 * background shows through, and needs no extra layer while inactive.
 */
fun Modifier.fadeTopEdge(active: () -> Boolean, height: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = if (active()) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        if (!active()) return@drawWithContent
        val fade = height.toPx()
        drawRect(
            Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, endY = fade),
            size = Size(size.width, fade),
            blendMode = BlendMode.DstOut,
        )
    }
