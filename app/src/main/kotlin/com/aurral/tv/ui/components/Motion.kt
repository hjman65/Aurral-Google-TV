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
