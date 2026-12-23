package com.aurral.tv.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.Track
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.components.Artwork
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val DRIFT_EVERY_MS = 60_000L

/** How far the cover and title sit from the middle, in turn: enough to rest the screen, too little to look off-centre. */
private val spots = listOf(0.dp to 0.dp, (-40).dp to (-22).dp, 40.dp to 22.dp, (-40).dp to 22.dp, 40.dp to (-22).dp)

/**
 * Now Playing when nobody has touched the remote for a while: only the cover
 * and title, dimmed on black in the middle of the screen. They glide a little
 * way every minute so nothing stays put long enough to mark the screen.
 * While [visible] the player fades to black, and then the cover and title fade in.
 */
@Composable
internal fun IdleNowPlaying(track: Track, visible: Boolean) {
    val black = remember { Animatable(0f) }
    val content = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        withContext(RealTime) {
            if (visible) {
                // One after the other: the player is gone before anything else appears.
                black.animateTo(1f, tween(2_500, easing = EaseInOut))
                delay(500)
                content.animateTo(1f, tween(4_000, easing = EaseInOut))
            } else {
                black.animateTo(0f, tween(400))
                content.snapTo(0f)
            }
        }
    }
    val shown by remember { derivedStateOf { black.value > 0f } }
    if (visible || shown) IdleContent(track, Modifier.graphicsLayer { alpha = black.value }, Modifier.graphicsLayer { alpha = content.value })
}

/** A TV set to hurry its animations still gets a slow fade: hurried, it looks like a jump. */
private object RealTime : MotionDurationScale {
    override val scaleFactor = 1f
}

@Composable
private fun IdleContent(track: Track, modifier: Modifier, contentModifier: Modifier) {
    var spot by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(DRIFT_EVERY_MS)
            spot = (spot + 1) % spots.size
        }
    }
    val x by animateDpAsState(spots[spot].first, tween(6_000, easing = FastOutSlowInEasing), label = "idle x")
    val y by animateDpAsState(spots[spot].second, tween(6_000, easing = FastOutSlowInEasing), label = "idle y")
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(
            contentModifier.offset { IntOffset(x.roundToPx(), y.roundToPx()) }.widthIn(max = 640.dp).alpha(0.6f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Artwork(track.artworkUrl, Modifier.size(300.dp), sizeHint = 340.dp, placeholder = Icons.Note, shape = RoundedCornerShape(16.dp))
            Spacer(Modifier.height(22.dp))
            Text(
                track.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(track.artist, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
