package com.aurral.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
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
