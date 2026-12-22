package com.aurral.tv.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.KeyboardSpace

/** The text field being typed in, and where it is on its page. */
@Stable
private class LiftState {
    var page: LayoutCoordinates? = null
    var field by mutableStateOf<FieldSpot?>(null)
}

@Stable
private class FieldSpot {
    /** Top and bottom on the page, before the page moves. */
    var edges by mutableStateOf<Pair<Float, Float>?>(null)
}

private val LocalLift = staticCompositionLocalOf<LiftState?> { null }

/** A page that slides up while one of its text fields is focused, so the keyboard doesn't cover the field. */
@Composable
fun KeyboardLift(content: @Composable () -> Unit) {
    val lift = remember { LiftState() }
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density).toFloat()
    val margin = with(density) { 16.dp.toPx() }
    val edges = lift.field?.edges
    val height = lift.page?.size?.height?.toFloat() ?: 0f
    val target = if (edges == null || height == 0f) 0f else KeyboardSpace.shift(edges.first, edges.second, height, keyboard, margin)
    val shift by animateFloatAsState(target, tween(MotionMs, easing = FastOutSlowInEasing), label = "keyboard")
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = shift }
            // Inside the layer, so places measured from here leave its movement out.
            .onPlaced { lift.page = it },
    ) {
        CompositionLocalProvider(LocalLift provides lift, content = content)
    }
}

/** Has the surrounding [KeyboardLift] keep this field clear of the keyboard while it is focused. */
fun Modifier.clearOfKeyboard(): Modifier = composed {
    val lift = LocalLift.current ?: return@composed Modifier
    val spot = remember { FieldSpot() }
    DisposableEffect(lift) { onDispose { if (lift.field === spot) lift.field = null } }
    Modifier
        .onFocusChanged {
            if (it.isFocused) lift.field = spot
            else if (lift.field === spot) lift.field = null
        }
        .onGloballyPositioned { field ->
            val page = lift.page?.takeIf { it.isAttached } ?: return@onGloballyPositioned
            val top = page.localPositionOf(field, Offset.Zero).y
            spot.edges = top to top + field.size.height
        }
}
